package com.betterbgu.app.core.network

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.URI
import java.util.Locale

class SyllabusParseException(
    message: String,
    val reasonCode: String = "parse_failed",
) : IOException(message)

object SyllabusLanguageState {
    const val UNKNOWN = 0
    const val HEBREW = 1
    const val ENGLISH = 2
}

object SyllabusStatus {
    const val AVAILABLE = "AVAILABLE"
    const val NOT_AVAILABLE = "NOT_AVAILABLE"
}

data class ParsedSyllabusLink(
    val syllabusId: Long,
    val url: String,
    val defaultLanguageState: Int,
)

@Serializable
data class SyllabusLanguageOption(
    val state: Int,
    val label: String,
    val url: String,
)

@Serializable
data class SyllabusDetailField(
    val key: String,
    val label: String,
    val values: List<String>,
)

@Serializable
data class SyllabusStaffGroupOption(
    val value: String,
    val label: String,
)

@Serializable
data class SyllabusStaffSession(
    val groupId: String,
    val mainGroupId: String,
    val roleType: String,
    val name: String,
    val email: String? = null,
    val officeHours: String? = null,
    val instructionMode: String? = null,
    val dateRange: String? = null,
    val location: String? = null,
    val schedule: String? = null,
)

@Serializable
data class SyllabusEvaluationItem(
    val name: String,
    val weightText: String,
    val weightPercent: Double? = null,
    val comment: String? = null,
    val timing: String? = null,
)

@Serializable
data class SyllabusOutlineRow(
    val indexLabel: String,
    val subject: String,
    val dateText: String? = null,
    val lessonFormat: String? = null,
    val readings: List<String> = emptyList(),
    val customValue: String? = null,
)

@Serializable
data class SyllabusBibliographyItem(
    val text: String,
    val isHeading: Boolean = false,
    val links: List<String> = emptyList(),
)

@Serializable
data class SyllabusSectionBlock(
    val type: String,
    val order: Int,
    val title: String,
    val details: List<SyllabusDetailField> = emptyList(),
    val staffGroupOptions: List<SyllabusStaffGroupOption> = emptyList(),
    val staffSessions: List<SyllabusStaffSession> = emptyList(),
    val textBody: String? = null,
    val numberedItems: List<String> = emptyList(),
    val evaluationTotalWeight: Int? = null,
    val evaluationItems: List<SyllabusEvaluationItem> = emptyList(),
    val outlineDateLabel: String? = null,
    val outlineFormatLabel: String? = null,
    val outlineReadingsLabel: String? = null,
    val outlineCustomColumnLabel: String? = null,
    val outlineRows: List<SyllabusOutlineRow> = emptyList(),
    val bibliographyItems: List<SyllabusBibliographyItem> = emptyList(),
) {
    fun hasContent(): Boolean = details.isNotEmpty() ||
        staffSessions.isNotEmpty() ||
        !textBody.isNullOrBlank() ||
        numberedItems.isNotEmpty() ||
        evaluationItems.isNotEmpty() ||
        outlineRows.isNotEmpty() ||
        bibliographyItems.isNotEmpty()
}

@Serializable
data class ParsedCourseSyllabus(
    val syllabusId: Long,
    val pageUrl: String,
    val languageState: Int,
    val isRtl: Boolean,
    val title: String,
    val titleHe: String = "",
    val titleEn: String = "",
    val courseNumber: String = "",
    val academicYear: String = "",
    val foreignYear: String = "",
    val semester: String = "",
    val degreeLevel: String = "",
    val credits: String = "",
    val hours: String = "",
    val passingGrade: String = "",
    val ects: String = "",
    val availableLanguages: List<SyllabusLanguageOption> = emptyList(),
    val blocks: List<SyllabusSectionBlock> = emptyList(),
    val languageUnavailableMessage: String? = null,
)

/**
 * Pure JVM parsers for BGU's Moodle `local_syllabus_creator` plugin:
 * - Course page header link discovery (`/course/view.php?id=<courseId>`)
 * - Full syllabus view page (`/local/syllabus_creator/syllabus_view.php?id=<syllabusId>&preview=1[&state=1|2]`)
 */
object MoodleSyllabusParsers {

    private val weightPercentRegex = Regex("""(\d+(?:\.\d+)?)\s*%?""")
    private val whitespaceRegex = Regex("""[ \t\u00A0]+""")
    private val multiBlankLinesRegex = Regex("""\n{3,}""")
    private val embeddedHtmlTagRegex = Regex(
        """</?(?:a|p|br|div|span|b|strong|i|em|u|ul|ol|li|h[1-6]|sup|sub|font|img|table|tbody|thead|tr|td|th|blockquote|pre|code|hr|small|mark|del|ins|center)\b[^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val nonHtmlLtRegex = Regex(
        """<(?!/?(?:a|p|br|div|span|b|strong|i|em|u|ul|ol|li|h[1-6]|sup|sub|font|img|table|tbody|thead|tr|td|th|blockquote|pre|code|hr|small|mark|del|ins|center)(?:\s|/|>))""",
        RegexOption.IGNORE_CASE,
    )
    private val unclosedAnchorTagRegex = Regex(
        """<a\b[^>]*href\s*=\s*(?:"(https?://[^"]+)"|'(https?://[^']+)'|(https?://[^\s>]+))[^>]*$""",
        RegexOption.IGNORE_CASE,
    )
    private val detailIgnoredClasses = setOf(
        "course-detail",
        "d-flex",
        "justify-content-start",
        "justify-content-end",
        "align-self-stretch",
        "align-items-start",
        "align-items-center",
        "g-4",
    )

    /**
     * Extracts the same-origin `local/syllabus_creator/syllabus_view.php` link from a Moodle
     * `/course/view.php?id=<courseId>` page.
     *
     * Returns `null` ONLY when the HTML is positively identified as a valid Moodle course page
     * that has no syllabus link. Throws [SyllabusParseException] if the page is malformed,
     * an error page, or not a recognizable Moodle course page.
     */
    fun parseSyllabusLinkFromCourseHtml(
        html: String,
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): ParsedSyllabusLink? {
        if (html.isBlank()) {
            throw SyllabusParseException("Empty response from Moodle course page", "empty_course_page")
        }
        val doc = Jsoup.parse(html, baseUrl)
        val hasFatalError = doc.selectFirst("div[data-rel=fatalerror], .errormessage, #notice .errorcode") != null
        val isCourseViewPage = doc.selectFirst(
            "body.path-course-view, #region-main .course-content, .page-context-header, #page-course-view-topics, #page-course-view-weeks",
        ) != null
        if (hasFatalError && !isCourseViewPage) {
            throw SyllabusParseException("Moodle returned an error page for the course", "course_fatal_error")
        }
        if (!isCourseViewPage) {
            throw SyllabusParseException("Unexpected Moodle course page layout", "invalid_course_page")
        }

        val candidates = buildList {
            addAll(doc.select(".page-context-header a[href*='local/syllabus_creator/syllabus_view.php']"))
            addAll(doc.select("a[href*='local/syllabus_creator/syllabus_view.php']"))
        }

        for (anchor in candidates) {
            val rawHref = anchor.attr("href").trim()
            if (rawHref.isBlank()) continue
            val resolved = resolveUrl(baseUrl, rawHref)
            if (!isSameOrigin(resolved, baseUrl)) continue
            val parsedUrl = resolved.toHttpUrlOrNull() ?: continue
            val syllabusId = parsedUrl.queryParameter("id")?.toLongOrNull() ?: continue
            if (syllabusId <= 0L) continue
            val state = parsedUrl.queryParameter("state")?.toIntOrNull()
                ?.takeIf { it == SyllabusLanguageState.HEBREW || it == SyllabusLanguageState.ENGLISH }
                ?: SyllabusLanguageState.UNKNOWN
            return ParsedSyllabusLink(
                syllabusId = syllabusId,
                url = resolved,
                defaultLanguageState = state,
            )
        }
        return null
    }

    /**
     * Parses a BGU `local_syllabus_creator/syllabus_view.php` HTML document into a structured
     * [ParsedCourseSyllabus].
     *
     * Throws [SyllabusParseException] whenever the page is not a recognizable syllabus view
     * or yields no parseable syllabus content (except when Moodle explicitly reports that only
     * the alternate language is available and lists it in the language dropdown).
     */
    fun parseSyllabusPageHtml(
        html: String,
        pageUrl: String,
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): ParsedCourseSyllabus {
        if (html.isBlank()) {
            throw SyllabusParseException("Empty syllabus page response", "empty_syllabus_page")
        }

        val doc = Jsoup.parse(html, pageUrl.ifBlank { baseUrl })
        val syllabusBody = doc.selectFirst(".syllabus_body")
            ?: throw SyllabusParseException("Missing syllabus body container", "missing_syllabus_body")
        val mainBlocks = syllabusBody.selectFirst(".main_blocks")
            ?: throw SyllabusParseException("Missing syllabus blocks container", "missing_main_blocks")

        val syllabusId = syllabusBody.selectFirst("input#syllabus_id")?.attr("value")?.trim()?.toLongOrNull()
            ?: pageUrl.toHttpUrlOrNull()?.queryParameter("id")?.toLongOrNull()
            ?: throw SyllabusParseException("Missing syllabus identifier", "missing_syllabus_id")

        val titleHe = cleanInlineText(syllabusBody.selectFirst("input#syllabus_name_he")?.attr("value").orEmpty())
        val titleEn = cleanInlineText(syllabusBody.selectFirst("input#syllabus_name_en")?.attr("value").orEmpty())
        val headerTitle = cleanInlineText(
            syllabusBody.selectFirst(".fix_on_scroll .course-name")?.text().orEmpty(),
        )
        val hiddenYear = cleanInlineText(syllabusBody.selectFirst("input#year")?.attr("value").orEmpty())

        val availableLanguages = parseAvailableLanguages(doc, baseUrl)

        val rawBlocks = collectOrderedBlockElements(mainBlocks)

        // Determine rendered page language strictly from the rendered page signals:
        // 1) Explicit ?state=1|2 query param
        // 2) Document <html lang="..." dir="..."> (Moodle always switches these on state=1 vs state=2)
        // 3) `.course-detail.hidden` only as a last-resort fallback (on BGU Moodle, `.course-detail.hidden`
        //    reflects the course's primary teaching language, e.g. "he" even when viewing state=2 in English!)
        val hiddenLangMarker = rawBlocks
            .firstOrNull { it.attr("data-type").equals("course_info", ignoreCase = true) }
            ?.selectFirst(".course-detail.hidden .course-detail-item")
            ?.text()
            ?.trim()
            ?.lowercase(Locale.US)
        val urlState = pageUrl.toHttpUrlOrNull()?.queryParameter("state")?.toIntOrNull()
        val htmlLang = doc.selectFirst("html")?.attr("lang")?.trim()?.lowercase(Locale.US).orEmpty()
        val htmlDir = doc.selectFirst("html")?.attr("dir")?.trim()?.lowercase(Locale.US).orEmpty()

        val languageState = when {
            urlState == SyllabusLanguageState.HEBREW -> SyllabusLanguageState.HEBREW
            urlState == SyllabusLanguageState.ENGLISH -> SyllabusLanguageState.ENGLISH
            htmlLang.startsWith("he") || htmlDir == "rtl" -> SyllabusLanguageState.HEBREW
            htmlLang.startsWith("en") || htmlDir == "ltr" -> SyllabusLanguageState.ENGLISH
            hiddenLangMarker == "he" -> SyllabusLanguageState.HEBREW
            hiddenLangMarker == "en" -> SyllabusLanguageState.ENGLISH
            else -> SyllabusLanguageState.UNKNOWN
        }
        val isRtl = when (languageState) {
            SyllabusLanguageState.HEBREW -> true
            SyllabusLanguageState.ENGLISH -> false
            else -> htmlDir == "rtl"
        }

        val parsedBlocks = rawBlocks.mapIndexedNotNull { idx, blockEl ->
            parseBlock(blockEl, fallbackOrder = idx + 1)
        }

        if (parsedBlocks.isEmpty()) {
            val mainText = cleanInlineText(mainBlocks.text())
            val hasAlternateLanguage = availableLanguages.any { it.state != languageState }
            if (hasAlternateLanguage && isLanguageUnavailableNotice(mainText)) {
                val resolvedTitle = headerTitle
                    .ifBlank { if (isRtl) titleHe.ifBlank { titleEn } else titleEn.ifBlank { titleHe } }
                return ParsedCourseSyllabus(
                    syllabusId = syllabusId,
                    pageUrl = pageUrl,
                    languageState = languageState,
                    isRtl = isRtl,
                    title = resolvedTitle,
                    titleHe = titleHe,
                    titleEn = titleEn,
                    academicYear = hiddenYear,
                    availableLanguages = availableLanguages,
                    blocks = emptyList(),
                    languageUnavailableMessage = mainText,
                )
            }
            throw SyllabusParseException("No parseable syllabus sections found", "empty_syllabus_blocks")
        }

        val nonEmptyBlocks = parsedBlocks.filter { it.hasContent() }
        if (nonEmptyBlocks.isEmpty()) {
            throw SyllabusParseException("Syllabus sections contained no readable content", "unparseable_syllabus_blocks")
        }

        val infoDetails = nonEmptyBlocks
            .firstOrNull { it.type == "course_info" }
            ?.details
            .orEmpty()
            .associateBy { it.key }

        fun detailValue(key: String): String =
            infoDetails[key]?.values?.firstOrNull().orEmpty()

        val resolvedTitle = headerTitle.ifBlank {
            if (isRtl) titleHe.ifBlank { titleEn } else titleEn.ifBlank { titleHe }
        }

        return ParsedCourseSyllabus(
            syllabusId = syllabusId,
            pageUrl = pageUrl,
            languageState = languageState,
            isRtl = isRtl,
            title = resolvedTitle,
            titleHe = titleHe,
            titleEn = titleEn,
            courseNumber = detailValue("course_number"),
            academicYear = detailValue("academic_year").ifBlank { hiddenYear },
            foreignYear = detailValue("foreign_year").ifBlank { hiddenYear },
            semester = detailValue("semester"),
            degreeLevel = detailValue("degree_level"),
            credits = detailValue("credits"),
            hours = detailValue("practice_hours"),
            passingGrade = detailValue("passing_grade"),
            ects = detailValue("ects"),
            availableLanguages = availableLanguages,
            blocks = nonEmptyBlocks,
        )
    }

    private fun parseAvailableLanguages(
        doc: org.jsoup.nodes.Document,
        baseUrl: String,
    ): List<SyllabusLanguageOption> {
        val seenStates = mutableSetOf<Int>()
        val result = mutableListOf<SyllabusLanguageOption>()
        val links = doc.select(".fix_on_scroll .dropdown-menu a.dropdown-item[href*='syllabus_view.php']")
        for (a in links) {
            val href = a.attr("href").trim()
            if (href.isBlank()) continue
            val resolved = resolveUrl(baseUrl, href)
            if (!isSameOrigin(resolved, baseUrl)) continue
            val parsedUrl = resolved.toHttpUrlOrNull() ?: continue
            val state = parsedUrl.queryParameter("state")?.toIntOrNull() ?: continue
            if (state != SyllabusLanguageState.HEBREW && state != SyllabusLanguageState.ENGLISH) continue
            if (!seenStates.add(state)) continue
            val label = cleanInlineText(a.text()).ifBlank {
                if (state == SyllabusLanguageState.HEBREW) "עברית" else "English"
            }
            result += SyllabusLanguageOption(state = state, label = label, url = resolved)
        }
        return result.sortedBy { it.state }
    }

    /**
     * Collects `.block-container` elements preserving BGU's two-zone layout:
     * 1. `.pin_blocks` (`course_info`, then `course_staff`)
     * 2. `#dynamic_blocks` in DOM order (avoiding `data-order` collisions between pinned & dynamic blocks)
     */
    private fun collectOrderedBlockElements(mainBlocks: Element): List<Element> {
        val ordered = mutableListOf<Element>()
        val seen = LinkedHashSet<Element>()

        val pinBlocks = mainBlocks.selectFirst(".pin_blocks")
        if (pinBlocks != null) {
            val pinned = pinBlocks.children().filter { it.hasClass("block-container") }
            val info = pinned.firstOrNull { it.attr("data-type").equals("course_info", ignoreCase = true) }
            val staff = pinned.firstOrNull { it.attr("data-type").equals("course_staff", ignoreCase = true) }
            if (info != null && seen.add(info)) ordered += info
            if (staff != null && seen.add(staff)) ordered += staff
            for (otherPin in pinned) {
                if (seen.add(otherPin)) ordered += otherPin
            }
        }

        val dynamicBlocks = mainBlocks.selectFirst("#dynamic_blocks, .dynamic_blocks")
        if (dynamicBlocks != null) {
            for (child in dynamicBlocks.children()) {
                if (child.hasClass("block-container") && seen.add(child)) {
                    ordered += child
                }
            }
        }

        // Fallback if a syllabus omits .pin_blocks / #dynamic_blocks wrappers
        if (ordered.isEmpty()) {
            for (el in mainBlocks.select("div.block-container")) {
                if (seen.add(el)) ordered += el
            }
        }
        return ordered
    }

    private fun parseBlock(blockEl: Element, fallbackOrder: Int): SyllabusSectionBlock? {
        val type = blockEl.attr("data-type").trim().lowercase(Locale.US).ifBlank { "custom" }
        val order = blockEl.attr("data-order").trim().toIntOrNull() ?: fallbackOrder
        val title = cleanInlineText(blockEl.selectFirst(".title .text")?.text().orEmpty())

        return when (type) {
            "course_info" -> parseCourseInfoBlock(blockEl, order, title)
            "course_staff" -> parseCourseStaffBlock(blockEl, order, title)
            "description", "free_text" -> parseFreeTextBlock(blockEl, type, order, title)
            "learn_outcome", "requirements" -> parseNumberedListBlock(blockEl, type, order, title)
            "manner_sessment" -> parseEvaluationBlock(blockEl, order, title)
            "study_subject" -> parseOutlineBlock(blockEl, order, title)
            "bibliography" -> parseBibliographyBlock(blockEl, order, title)
            else -> parseGenericCustomBlock(blockEl, type, order, title)
        }
    }

    private fun parseCourseInfoBlock(
        blockEl: Element,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val fields = mutableListOf<SyllabusDetailField>()
        for (row in blockEl.select(".course-details .course-detail")) {
            if (row.hasClass("hidden")) continue
            val key = row.classNames()
                .firstOrNull { it !in detailIgnoredClasses }
                ?.lowercase(Locale.US)
                .orEmpty()
            val label = cleanInlineText(row.selectFirst(".course-detail-desc")?.text().orEmpty())
            val itemEl = row.selectFirst(".course-detail-item") ?: continue
            val values = if (itemEl.tagName().equals("ul", ignoreCase = true) || itemEl.select("li").isNotEmpty()) {
                itemEl.select("li").mapNotNull { li ->
                    cleanInlineText(li.text()).takeIf { it.isNotBlank() }
                }
            } else {
                listOfNotNull(cleanInlineText(itemEl.text()).takeIf { it.isNotBlank() })
            }
            if (label.isNotBlank() && values.isNotEmpty()) {
                fields += SyllabusDetailField(
                    key = key.ifBlank { label.lowercase(Locale.US) },
                    label = label,
                    values = values,
                )
            }
        }
        return SyllabusSectionBlock(
            type = "course_info",
            order = order,
            title = title.ifBlank { "Course Details" },
            details = fields,
        )
    }

    private fun parseCourseStaffBlock(
        blockEl: Element,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val groupOptions = blockEl.select("select.filter_select option").mapNotNull { opt ->
            val value = opt.attr("value").trim()
            val label = cleanInlineText(opt.text())
            if (value.isNotBlank() && label.isNotBlank()) {
                SyllabusStaffGroupOption(value = value, label = label)
            } else {
                null
            }
        }

        val sessions = mutableListOf<SyllabusStaffSession>()
        // Strictly scope under .course-staff .group-container .lecturer-warpper (never .titles header)
        for (groupContainer in blockEl.select(".course-staff .group-container")) {
            val groupId = groupContainer.attr("group").trim()
            val mainGroupId = groupContainer.attr("main_group").trim().ifBlank { groupId }

            for (wrapper in groupContainer.select(".lecturer-warpper")) {
                val name = cleanInlineText(wrapper.selectFirst(".lecturer-name .col-text")?.text().orEmpty())
                val email = cleanInlineText(wrapper.selectFirst(".lecturer-email .col-text")?.text().orEmpty())
                    .takeIf { it.contains("@") }
                val roleType = cleanInlineText(wrapper.selectFirst(".lecturer-info-data .type .col-text")?.text().orEmpty())
                val officeHours = extractMultilineText(wrapper.selectFirst(".reception_hours .col-text"))
                    .takeIf { it.isNotBlank() }

                val modeLines = extractChildDivLines(wrapper.selectFirst(".learning_mode .col-text"))
                val instructionMode = modeLines.firstOrNull()?.takeIf { it.isNotBlank() }
                val dateRange = modeLines.drop(1).joinToString(" · ").takeIf { it.isNotBlank() }

                val location = extractChildDivLines(wrapper.selectFirst(".learning_place .col-text"))
                    .joinToString(", ")
                    .takeIf { it.isNotBlank() }

                val schedule = extractChildDivLines(wrapper.selectFirst(".learning_time .col-text"))
                    .joinToString(" ")
                    .takeIf { it.isNotBlank() }

                if (name.isBlank() && roleType.isBlank() && schedule.isNullOrBlank()) continue

                sessions += SyllabusStaffSession(
                    groupId = groupId,
                    mainGroupId = mainGroupId,
                    roleType = roleType,
                    name = name,
                    email = email,
                    officeHours = officeHours,
                    instructionMode = instructionMode,
                    dateRange = dateRange,
                    location = location,
                    schedule = schedule,
                )
            }
        }

        return SyllabusSectionBlock(
            type = "course_staff",
            order = order,
            title = title.ifBlank { "Course Staff" },
            staffGroupOptions = groupOptions,
            staffSessions = sessions,
        )
    }

    private fun parseFreeTextBlock(
        blockEl: Element,
        type: String,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val textEl = blockEl.selectFirst(".plain-text-t")
        val body = extractMultilineText(textEl)
        return SyllabusSectionBlock(
            type = type,
            order = order,
            title = title.ifBlank { if (type == "description") "Course Description" else "Notes" },
            textBody = body.takeIf { it.isNotBlank() },
        )
    }

    private fun parseNumberedListBlock(
        blockEl: Element,
        type: String,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val items = blockEl.select(".item_row_p .text-p")
            .map { extractMultilineText(it) }
            .filter { it.isNotBlank() }
        val fallbackBody = if (items.isEmpty()) {
            extractMultilineText(blockEl.selectFirst(".plain-text-t")).takeIf { it.isNotBlank() }
        } else {
            null
        }
        return SyllabusSectionBlock(
            type = type,
            order = order,
            title = title.ifBlank {
                if (type == "learn_outcome") "Learning Outcomes" else "Course Requirements"
            },
            numberedItems = items,
            textBody = fallbackBody,
        )
    }

    private fun parseEvaluationBlock(
        blockEl: Element,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val totalWeight = blockEl.selectFirst("input#total_weight")?.attr("value")?.trim()?.toIntOrNull()
        val items = mutableListOf<SyllabusEvaluationItem>()
        for (row in blockEl.select(".td_manner")) {
            val name = cleanInlineText(row.selectFirst(".grade_component_name")?.text().orEmpty())
            val weightText = cleanInlineText(row.selectFirst(".ms_weight")?.text().orEmpty())
            val comment = extractMultilineText(row.selectFirst(".ms_comments")).takeIf { it.isNotBlank() }
            val timing = cleanInlineText(row.selectFirst(".grade_component_term")?.text().orEmpty())
                .takeIf { it.isNotBlank() }
            if (name.isBlank() && weightText.isBlank() && comment.isNullOrBlank()) continue
            val weightPercent = parseWeightPercent(weightText)
            items += SyllabusEvaluationItem(
                name = name,
                weightText = weightText,
                weightPercent = weightPercent,
                comment = comment,
                timing = timing,
            )
        }
        return SyllabusSectionBlock(
            type = "manner_sessment",
            order = order,
            title = title.ifBlank { "Evaluation Methods" },
            evaluationTotalWeight = totalWeight,
            evaluationItems = items,
        )
    }

    private fun parseOutlineBlock(
        blockEl: Element,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val headerRow = blockEl.selectFirst(".border_title")
        val dateHeader = headerRow?.selectFirst(".col_date")
        val modelHeader = headerRow?.selectFirst(".col_model")
        val bibHeader = headerRow?.selectFirst(".col_bib")
        val otherHeader = headerRow?.selectFirst(".col_other")

        val showDateCol = dateHeader != null && !isHiddenElement(dateHeader)
        val showModelCol = modelHeader != null && !isHiddenElement(modelHeader)
        val showBibCol = bibHeader != null && !isHiddenElement(bibHeader)
        val showOtherCol = otherHeader != null && !isHiddenElement(otherHeader)

        val dateLabel = if (showDateCol) cleanInlineText(dateHeader?.text().orEmpty()).takeIf { it.isNotBlank() } else null
        val formatLabel = if (showModelCol) cleanInlineText(modelHeader?.text().orEmpty()).takeIf { it.isNotBlank() } else null
        val readingsLabel = if (showBibCol) cleanInlineText(bibHeader?.text().orEmpty()).takeIf { it.isNotBlank() } else null
        val customLabel = if (showOtherCol) cleanInlineText(otherHeader?.text().orEmpty()).takeIf { it.isNotBlank() } else null

        val rows = mutableListOf<SyllabusOutlineRow>()
        for ((idx, rowEl) in blockEl.select(".border_rows .p-study-row").withIndex()) {
            val indexLabel = cleanInlineText(rowEl.selectFirst(".num_row")?.text().orEmpty())
                .trimEnd('.')
                .ifBlank { "${idx + 1}" }
            val subject = extractMultilineText(rowEl.selectFirst(".sub-t"))

            val dateEl = rowEl.selectFirst(".date-t")
            val dateText = if (showDateCol && dateEl != null && !isHiddenElement(dateEl)) {
                cleanInlineText(dateEl.text()).takeIf { it.isNotBlank() }
            } else {
                null
            }

            val modelEl = rowEl.selectFirst(".model-t")
            val lessonFormat = if (showModelCol && modelEl != null && !isHiddenElement(modelEl)) {
                cleanInlineText(modelEl.text()).takeIf { it.isNotBlank() }
            } else {
                null
            }

            val readings = if (showBibCol) {
                rowEl.select(".bib .bib-t")
                    .filterNot { isHiddenElement(it) }
                    .map { extractMultilineText(it) }
                    .filter { it.isNotBlank() }
            } else {
                emptyList()
            }

            val otherEl = rowEl.selectFirst(".other-t")
            val customValue = if (showOtherCol && otherEl != null && !isHiddenElement(otherEl)) {
                extractMultilineText(otherEl)
                    .takeIf { it.isNotBlank() && !isPlaceholderDashes(it) }
            } else {
                null
            }

            if (subject.isBlank() && dateText == null && readings.isEmpty() && customValue == null) continue

            rows += SyllabusOutlineRow(
                indexLabel = indexLabel,
                subject = subject,
                dateText = dateText,
                lessonFormat = lessonFormat,
                readings = readings,
                customValue = customValue,
            )
        }

        return SyllabusSectionBlock(
            type = "study_subject",
            order = order,
            title = title.ifBlank { "Course Outline & Schedule" },
            outlineDateLabel = dateLabel,
            outlineFormatLabel = formatLabel,
            outlineReadingsLabel = readingsLabel,
            outlineCustomColumnLabel = customLabel,
            outlineRows = rows,
        )
    }

    private fun parseBibliographyBlock(
        blockEl: Element,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val items = mutableListOf<SyllabusBibliographyItem>()
        for (itemEl in blockEl.select(".bibliography-item")) {
            val isHeading = itemEl.attr("is_title").equals("true", ignoreCase = true) ||
                itemEl.hasClass("bb_item_print_title")
            val textContainer = itemEl.selectFirst(".bb_text") ?: itemEl
            val (text, links) = extractTextAndLinks(textContainer, stripRedundantUrlAnchors = true)
            if (text.isBlank() && links.isEmpty()) continue
            items += SyllabusBibliographyItem(
                text = text.ifBlank { links.first() },
                isHeading = isHeading,
                links = links,
            )
        }
        return SyllabusSectionBlock(
            type = "bibliography",
            order = order,
            title = title.ifBlank { "Bibliography" },
            bibliographyItems = items,
        )
    }

    private fun parseGenericCustomBlock(
        blockEl: Element,
        type: String,
        order: Int,
        title: String,
    ): SyllabusSectionBlock {
        val clone = blockEl.clone()
        clone.select(".title, script, style, input, select").remove()
        val body = extractMultilineText(clone).takeIf { it.isNotBlank() }
        return SyllabusSectionBlock(
            type = type,
            order = order,
            title = title.ifBlank { "Additional Information" },
            textBody = body,
        )
    }

    private fun parseWeightPercent(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val match = weightPercentRegex.find(trimmed) ?: return null
        return match.groupValues.getOrNull(1)?.toDoubleOrNull()?.takeIf { it >= 0.0 }
    }

    private fun isLanguageUnavailableNotice(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase(Locale.US)
        return lower.contains("אינו זמין") ||
            lower.contains("לא זמין") ||
            lower.contains("not available") ||
            lower.contains("unavailable")
    }

    private fun isHiddenElement(el: Element): Boolean {
        var curr: Element? = el
        while (curr != null) {
            if (curr.hasClass("hidden") || curr.hasClass("d-none")) return true
            if (curr.hasClass("block-container")) break
            curr = curr.parent()
        }
        return false
    }

    private fun isPlaceholderDashes(text: String): Boolean {
        val compact = text.trim()
        return compact.length >= 3 && compact.all { it == '-' || it == '–' || it == '—' || it == '_' }
    }

    private fun extractChildDivLines(el: Element?): List<String> {
        if (el == null) return emptyList()
        val childDivs = el.children().filter { it.tagName().equals("div", ignoreCase = true) }
        return if (childDivs.isNotEmpty()) {
            childDivs.mapNotNull { div ->
                cleanInlineText(div.text()).takeIf { it.isNotBlank() }
            }
        } else {
            extractMultilineText(el)
                .lines()
                .map { it.trim() }
                .filter { it.isNotBlank() }
        }
    }

    /**
     * Repairs cached payloads parsed by older app builds where double-escaped HTML tags
     * (such as `&lt;a href="..."&gt;` inside BGU `.bb_text` bibliography entries) leaked into
     * plain-text fields. No-ops cheaply when no embedded HTML tags are present.
     */
    fun sanitizeCachedPayload(payload: ParsedCourseSyllabus): ParsedCourseSyllabus {
        var changed = false
        val cleanedBlocks = payload.blocks.map { block ->
            var blockChanged = false
            val cleanedBib = block.bibliographyItems.map { item ->
                if (hasEmbeddedHtml(item.text)) {
                    val (cleanText, extractedLinks) = sanitizeEmbeddedHtmlText(
                        raw = item.text,
                        stripRedundantUrlAnchors = true,
                    )
                    val mergedLinks = (item.links + extractedLinks).distinct()
                    val finalText = cleanText.ifBlank { mergedLinks.firstOrNull().orEmpty() }
                    if (finalText != item.text || mergedLinks != item.links) {
                        blockChanged = true
                        item.copy(text = finalText, links = mergedLinks)
                    } else {
                        item
                    }
                } else {
                    item
                }
            }
            val cleanedTextBody = block.textBody?.let { body ->
                if (hasEmbeddedHtml(body)) {
                    val cleaned = sanitizeEmbeddedHtmlText(body, stripRedundantUrlAnchors = false).first
                    if (cleaned != body) blockChanged = true
                    cleaned
                } else {
                    body
                }
            }
            val cleanedNumbered = block.numberedItems.map { entry ->
                if (hasEmbeddedHtml(entry)) {
                    val cleaned = sanitizeEmbeddedHtmlText(entry, stripRedundantUrlAnchors = false).first
                    if (cleaned != entry) blockChanged = true
                    cleaned
                } else {
                    entry
                }
            }
            if (blockChanged) {
                changed = true
                block.copy(
                    bibliographyItems = cleanedBib,
                    textBody = cleanedTextBody,
                    numberedItems = cleanedNumbered,
                )
            } else {
                block
            }
        }
        return if (changed) payload.copy(blocks = cleanedBlocks) else payload
    }

    private fun extractMultilineText(el: Element?): String =
        extractTextAndLinks(el, stripRedundantUrlAnchors = false).first

    private fun extractTextAndLinks(
        el: Element?,
        stripRedundantUrlAnchors: Boolean,
    ): Pair<String, List<String>> {
        if (el == null) return "" to emptyList()
        val clone = el.clone()
        val links = LinkedHashSet<String>()
        collectAndOptionallyStripAnchors(clone, links, stripRedundantUrlAnchors)
        clone.select("br").forEach { br -> br.replaceWith(TextNode("\n")) }
        clone.select("p, div, li").forEach { block -> block.appendChild(TextNode("\n")) }
        val raw = clone.wholeText()
        val unescaped = unescapeRepeatedly(raw)
        val (cleanText, embeddedLinks) = sanitizeEmbeddedHtmlText(
            raw = unescaped,
            stripRedundantUrlAnchors = stripRedundantUrlAnchors,
        )
        links.addAll(embeddedLinks)
        return cleanText to links.toList()
    }

    private fun sanitizeEmbeddedHtmlText(
        raw: String,
        stripRedundantUrlAnchors: Boolean,
    ): Pair<String, List<String>> {
        val links = LinkedHashSet<String>()
        var current = unescapeRepeatedly(raw)

        repeat(2) {
            if (!embeddedHtmlTagRegex.containsMatchIn(current)) return@repeat
            val safeFragmentHtml = nonHtmlLtRegex.replace(current, "&lt;")
            val fragment = Jsoup.parseBodyFragment(safeFragmentHtml).body()
            collectAndOptionallyStripAnchors(fragment, links, stripRedundantUrlAnchors)
            fragment.select("br").forEach { br -> br.replaceWith(TextNode("\n")) }
            fragment.select("p, div, li").forEach { block -> block.appendChild(TextNode("\n")) }
            current = unescapeRepeatedly(fragment.wholeText())
        }

        // Also handle truncated/unclosed `<a href="https://...` tails if Moodle clipped an anchor mid-tag
        unclosedAnchorTagRegex.find(current)?.let { match ->
            val rawUrl = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty()
            normalizeExternalHttpUrl(rawUrl)?.let { links.add(it) }
            current = current.removeRange(match.range)
        }

        val normalizedLines = current
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { line -> whitespaceRegex.replace(line, " ").trim() }
            .joinToString("\n")
        val cleaned = multiBlankLinesRegex.replace(normalizedLines, "\n\n").trim()
        return cleaned to links.toList()
    }

    private fun collectAndOptionallyStripAnchors(
        root: Element,
        links: LinkedHashSet<String>,
        stripRedundantUrlAnchors: Boolean,
    ) {
        val anchors = root.select("a[href]")
        for (a in anchors) {
            val normalizedUrl = normalizeExternalHttpUrl(unescapeRepeatedly(a.attr("href"))) ?: continue
            links.add(normalizedUrl)
            if (stripRedundantUrlAnchors && isRedundantUrlAnchorText(a.text(), normalizedUrl)) {
                val anchorHtmlBackup = a.text()
                a.text("")
                if (root.text().isBlank()) {
                    a.text(anchorHtmlBackup)
                }
            }
        }
    }

    private fun normalizeExternalHttpUrl(rawHref: String): String? {
        val trimmed = rawHref.trim()
        if (trimmed.isBlank()) return null
        val candidate = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        return candidate.takeIf {
            it.startsWith("https://", ignoreCase = true) ||
                it.startsWith("http://", ignoreCase = true)
        }
    }

    private fun isRedundantUrlAnchorText(anchorText: String, href: String): Boolean {
        val cleanAnchor = anchorText.trim().trimEnd('/')
        val cleanHref = href.trim().trimEnd('/')
        if (cleanAnchor.isEmpty()) return true
        if (cleanAnchor.equals(cleanHref, ignoreCase = true)) return true
        val noSchemeHref = cleanHref.removePrefix("https://").removePrefix("http://")
        val noSchemeAnchor = cleanAnchor.removePrefix("https://").removePrefix("http://")
        return noSchemeAnchor.equals(noSchemeHref, ignoreCase = true)
    }

    private fun hasEmbeddedHtml(text: String): Boolean =
        embeddedHtmlTagRegex.containsMatchIn(text) || unclosedAnchorTagRegex.containsMatchIn(text)

    private fun cleanInlineText(raw: String): String {
        if (raw.isBlank()) return ""
        val unescaped = unescapeRepeatedly(raw)
        val plain = if (hasEmbeddedHtml(unescaped)) {
            sanitizeEmbeddedHtmlText(unescaped, stripRedundantUrlAnchors = false).first
        } else {
            unescaped
        }
        return whitespaceRegex.replace(plain.replace('\n', ' ').replace('\r', ' '), " ").trim()
    }

    private fun unescapeRepeatedly(raw: String): String {
        var current = raw
        repeat(2) {
            val next = Parser.unescapeEntities(current, false)
            if (next == current) return current
            current = next
        }
        return current
    }

    fun isSameOrigin(url: String, baseUrl: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        val base = baseUrl.trim().toHttpUrlOrNull() ?: return false
        return parsed.username.isEmpty() &&
            parsed.password.isEmpty() &&
            parsed.scheme.equals(base.scheme, ignoreCase = true) &&
            parsed.host.equals(base.host, ignoreCase = true) &&
            parsed.port == base.port
    }

    private fun resolveUrl(baseUrl: String, href: String): String {
        val trimmed = href.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            URI(baseUrl).resolve(trimmed).toString()
        }.getOrDefault(trimmed)
    }
}
