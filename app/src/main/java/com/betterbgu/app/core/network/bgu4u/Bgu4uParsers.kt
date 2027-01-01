package com.betterbgu.app.core.network.bgu4u

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jsoup.Jsoup

data class ApexPageItem(
    val name: String,
    val value: String,
    val checksum: String? = null,
)

data class ApexFormTokens(
    val flowId: String,
    val stepId: String,
    val instance: String,
    val submissionId: String,
    val reloadOnSubmit: String,
    val salt: String,
    val protectedItems: String,
    val rowVersion: String,
    val formRegionChecksumsRaw: String,
    val baseHref: String?,
    val formAction: String,
    val items: List<ApexPageItem>,
)

data class KioskSidebarLinks(
    val page22Href: String?,
    val page16Href: String?,
    val page3Href: String?,
)

data class Bgu4uDegreeOption(
    val code: String,
    val label: String,
)

data class ParsedGeneratePdfForm(
    val action: String,
    val fields: Map<String, String>,
)

enum class Bgu4uSittingType {
    MOED_A,
    MOED_B,
    MOED_C,
    MOED_D,
    MIDTERM,
    OTHER,
}

data class ClassifiedSitting(
    val type: Bgu4uSittingType,
    val moedNumber: Int?,
    val midtermNumber: Int?,
    val displayLabelHe: String,
)

data class ParsedPage22ExamRow(
    val moedLabel: String,
    val moedNumber: Int?,
    val sittingType: Bgu4uSittingType = Bgu4uSittingType.OTHER,
    val midtermNumber: Int? = null,
    val examDate: String?,
    val examGrade: Double?,
    val finalGrade: Double?,
    val examDistributionId: String?,
    val finalDistributionId: String?,
    val hiddenDistributionId: String? = null,
    val lecturerNote: String?,
)

data class ParsedPage35Page(
    val courseDetails: String?,
    val examDate: String?,
    val dataDate: String?,
    val mean: Double?,
    val stdDev: Double?,
    val salt: String?,
    val chartAjaxIdentifier: String?,
)

data class GradeDistributionBucket(
    val label: String,
    val count: Int,
)

data class ParsedGradeDistribution(
    val courseCode: String?,
    val courseName: String?,
    val year: Int?,
    val semester: Int?,
    val termLabel: String?,
    val buckets: List<GradeDistributionBucket>,
    val totalExaminees: Int,
    val mean: Double?,
    val stdDev: Double?,
    val examDate: String? = null,
    val dataDate: String? = null,
)

/**
 * Pure-JVM parsers for BGU4U Oracle APEX 20.2 HTML, inline scripts, Page 35 JET JSON,
 * and `reports4u22.bgu.ac.il/GeneratePDF.php` auto-submit forms.
 */
object Bgu4uParsers {

    val CANONICAL_BUCKETS: List<String> = listOf(
        "0-55",
        "56-59",
        "60-64",
        "65-69",
        "70-74",
        "75-79",
        "80-84",
        "85-89",
        "90-94",
        "94<",
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val pKeyRegex = Regex("""p_key=([0-9A-Fa-f]{16,64})""")
    private val outInstitutionRegex = Regex("""out_institution=(\d+)""")
    private val daEventRegex = Regex("""DAEvent['"]\s*,\s*\[\s*\[\s*['"]?(\d+)['"]?\s*,\s*['"]?([12])['"]?\s*]""")
    private val moedNumRegex = Regex("""(\d+)""")
    private val midtermNumAfterKeywordRegex = Regex(
        """(?:בוחן|בחן|midterm|quiz)\s*[-:#]?\s*(\d+)""",
        RegexOption.IGNORE_CASE,
    )
    private val leadingNumRegex = Regex("""^(\d+)""")
    private val moedALetterRegex = Regex("""(^|[\s(\-])א['"״׳]?([\s)\-]|$)""")
    private val moedBLetterRegex = Regex("""(^|[\s(\-])ב['"״׳]?([\s)\-]|$)""")
    private val moedCLetterRegex = Regex("""(^|[\s(\-])ג['"״׳]?([\s)\-]|$)""")
    private val moedDLetterRegex = Regex("""(^|[\s(\-])ד['"״׳]?([\s)\-]|$)""")
    private val alertTextRegex = Regex("""alert\(\s*'([^']*)'\s*\)""")
    private val unicodeEscapeRegex = Regex("""\\u([0-9A-Fa-f]{4})""")
    private val page22LinkRegex = Regex("""((?:https?://[^"'\s<>]+)?(?:/apex/)?10g/r/f_kiosk1009/22\?[^"'\s<>]+)""")
    private val page16LinkRegex = Regex("""((?:https?://[^"'\s<>]+)?(?:/apex/)?10g/r/f_kiosk1009/16\?[^"'\s<>]+)""")
    private val page3LinkRegex = Regex("""((?:https?://[^"'\s<>]+)?(?:/apex/)?10g/r/f_kiosk1009/3\?[^"'\s<>]+)""")
    private val ajaxIdRegex = Regex("""["']?ajaxIdentifier["']?\s*:\s*["']([^"']+)["']""")
    // Oracle APEX region plugin ajaxIdentifiers begin with Base64("REGION TYPE") = "UkVHSU9OIFRZUEV"
    private val regionPluginAjaxIdRegex = Regex(
        """["'](UkVHSU9OIFRZUEV[A-Za-z0-9_+~=-]+(?:\\u002[Ff]|\\/|[/_-])[A-Za-z0-9_+=-]+)["']""",
    )
    private val sessionParamRegex = Regex("""(?i)[?&]session=(\d+)""")

    fun parseApexFormTokens(html: String): ApexFormTokens? {
        val doc = Jsoup.parse(html)
        val form = doc.selectFirst("form#wwvFlowForm")
            ?: doc.selectFirst("form[action*=wwv_flow.accept]")
            ?: return null

        val inputs = form.select("input")
        fun inputVal(id: String, name: String? = null): String? {
            return inputs.firstOrNull { it.id() == id }?.attr("value")
                ?: name?.let { n -> inputs.firstOrNull { it.attr("name") == n }?.attr("value") }
        }

        val flowId = inputVal("pFlowId", "p_flow_id")?.takeIf { it.isNotBlank() } ?: return null
        val stepId = inputVal("pFlowStepId", "p_flow_step_id")?.takeIf { it.isNotBlank() } ?: return null
        val instance = inputVal("pInstance", "p_instance").orEmpty()
        val submissionId = inputVal("pPageSubmissionId", "p_page_submission_id").orEmpty()
        val reloadOnSubmit = inputVal("pReloadOnSubmit", "p_reload_on_submit")?.ifBlank { "S" } ?: "S"
        val salt = inputVal("pSalt").orEmpty()
        val protectedItems = inputVal("pPageItemsProtected").orEmpty()
        val rowVersion = inputVal("pPageItemsRowVersion").orEmpty()
        val formRegionChecksums = inputVal("pPageFormRegionChecksums")
            ?.trim()
            ?.takeIf { it.startsWith("[") && it.endsWith("]") }
            ?: "[]"

        val checksumByItem = HashMap<String, String>()
        for (input in inputs) {
            val target = input.attr("data-for").trim()
            val ck = input.attr("value")
            if (target.isNotEmpty() && ck.isNotEmpty()) {
                checksumByItem[target] = ck
            }
        }

        val items = ArrayList<ApexPageItem>()
        val seenNames = HashSet<String>()
        for (input in inputs) {
            val type = input.attr("type").trim().lowercase()
            if (type == "button" || type == "submit" || type == "reset" || type == "image") continue
            val name = input.attr("name").trim()
            if (name.isEmpty() || name.startsWith("p_")) continue
            if (!seenNames.add(name)) continue
            items.add(
                ApexPageItem(
                    name = name,
                    value = input.attr("value"),
                    checksum = checksumByItem[name],
                ),
            )
        }

        return ApexFormTokens(
            flowId = flowId,
            stepId = stepId,
            instance = instance,
            submissionId = submissionId,
            reloadOnSubmit = reloadOnSubmit,
            salt = salt,
            protectedItems = protectedItems,
            rowVersion = rowVersion,
            formRegionChecksumsRaw = formRegionChecksums,
            baseHref = doc.selectFirst("base[href]")?.attr("href")?.takeIf { it.isNotBlank() },
            formAction = form.attr("action").ifBlank { "wwv_flow.accept" },
            items = items,
        )
    }

    fun buildApexSubmitJson(
        tokens: ApexFormTokens,
        itemOverrides: Map<String, String>,
        orderedItemNames: List<String>? = null,
    ): String {
        val byName = tokens.items.associateBy { it.name }
        val names = orderedItemNames ?: (tokens.items.map { it.name } + itemOverrides.keys).distinct()

        val checksumArray = runCatching {
            json.parseToJsonElement(tokens.formRegionChecksumsRaw).jsonArray
        }.getOrElse { JsonArray(emptyList()) }

        val root = buildJsonObject {
            put(
                "pageItems",
                buildJsonObject {
                    put(
                        "itemsToSubmit",
                        buildJsonArray {
                            for (name in names) {
                                val existing = byName[name]
                                val value = itemOverrides[name] ?: existing?.value ?: continue
                                add(
                                    buildJsonObject {
                                        put("n", name)
                                        put("v", value)
                                        existing?.checksum?.takeIf { it.isNotEmpty() }?.let { ck ->
                                            put("ck", ck)
                                        }
                                    },
                                )
                            }
                        },
                    )
                    put("protected", tokens.protectedItems)
                    put("rowVersion", tokens.rowVersion)
                    put("formRegionChecksums", checksumArray)
                },
            )
            put("salt", tokens.salt)
        }
        return root.toString()
    }

    fun buildJetChartAjaxJson(
        salt: String,
        protectedItems: String? = null,
        rowVersion: String = "",
    ): String {
        return buildJsonObject {
            if (protectedItems != null) {
                put(
                    "pageItems",
                    buildJsonObject {
                        put("itemsToSubmit", buildJsonArray {})
                        put("protected", protectedItems)
                        put("rowVersion", rowVersion)
                    },
                )
            }
            put("salt", salt)
        }.toString()
    }

    fun extractSessionIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return sessionParamRegex.find(url)?.groupValues?.getOrNull(1)
    }

    fun extractRedirectUrlFromJson(body: String): String? {
        if (!body.trimStart().startsWith("{")) return null
        return runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            obj["redirectURL"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun isF5WafBlockPage(html: String): Boolean {
        return html.contains("Request Error Please Recheck Your Input", ignoreCase = true) ||
            html.contains("הייתה שגיאה בבקשה")
    }

    fun isSessionExpired(html: String, finalUrl: String? = null): Boolean {
        if (html.contains("BGU-1202") ||
            html.contains("Session expired", ignoreCase = true) ||
            html.contains("פג תוקף")
        ) {
            return true
        }
        if (finalUrl != null && finalUrl.contains("login_desktop", ignoreCase = true)) {
            return true
        }
        return html.contains("id=\"P101_X2\"") && html.contains("id=\"P101_X3\"")
    }

    fun extractLoginErrorMessage(html: String): String? {
        val doc = Jsoup.parse(html)
        val alertText = doc.select(
            ".t-Alert--warning .t-Alert-body, .t-Alert--danger .t-Alert-body, .u-Notification-message, #t_Alert_Notification .t-Alert-title, .a-Notification-item",
        ).text().trim()
        if (alertText.isNotEmpty()) return alertText
        if (html.contains("BGU-1202")) return "Session expired. Please sign in again."
        return null
    }

    fun extractKioskSidebarLinks(html: String): KioskSidebarLinks {
        val unescaped = unescapeJsonStrings(Jsoup.parseBodyFragment(html).html().ifBlank { html })
        val rawUnescaped = unescapeJsonStrings(html)
        val combined = "$rawUnescaped\n$unescaped"
        return KioskSidebarLinks(
            page22Href = page22LinkRegex.find(combined)?.groupValues?.getOrNull(1)?.let(::decodeHtmlAmpersand),
            page16Href = page16LinkRegex.find(combined)?.groupValues?.getOrNull(1)?.let(::decodeHtmlAmpersand),
            page3Href = page3LinkRegex.find(combined)?.groupValues?.getOrNull(1)?.let(::decodeHtmlAmpersand),
        )
    }

    fun extractPKey(html: String): String? {
        val unescaped = unescapeJsonStrings(html)
        return pKeyRegex.find(unescaped)?.groupValues?.getOrNull(1)
    }

    /**
     * Extracts the student's BGU4U institution code (`0` = Beer-Sheva, `4` = Eilat, etc.)
     * from Page 22's hidden `P22_INSTITUTION` input or `GeneratePDF.php` `out_institution=` script.
     */
    fun extractPage22Institution(html: String): Int? {
        val doc = Jsoup.parse(html)
        val inputVal = doc.selectFirst("input#P22_INSTITUTION, input[name=P22_INSTITUTION]")
            ?.attr("value")
            ?.trim()
            ?.toIntOrNull()
        if (inputVal != null) return inputVal

        val unescaped = unescapeJsonStrings(html)
        return outInstitutionRegex.find(unescaped)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun extractPage16Degrees(html: String): List<Bgu4uDegreeOption> {
        val doc = Jsoup.parse(html)
        val select = doc.selectFirst("select#P16_DEGREE") ?: return emptyList()
        return select.select("option").mapNotNull { opt ->
            val code = opt.attr("value").trim()
            val label = opt.text().trim()
            if (code.isEmpty()) null else Bgu4uDegreeOption(code = code, label = label)
        }
    }

    /**
     * Classifies a BGU4U Page 22 or Gezer sitting label (`1(א')`, `2(ב')`, `3(ג')`, `מיוחד`, `4(ד')`,
     * `בוחן 1`, `בוחן 2`, `בוחן אמצע`, etc.). Checks midterm/quiz keywords FIRST so `בוחן` never
     * falsely matches the letter `ב` (Moed B) or digits `1`/`2` as Moed A/B.
     */
    fun classifySittingLabel(rawLabel: String): ClassifiedSitting {
        val trimmed = rawLabel.trim()
        if (trimmed.isEmpty()) {
            return ClassifiedSitting(Bgu4uSittingType.OTHER, null, null, "")
        }

        // 1. Midterms / Quizzes FIRST (avoid matching 'ב' inside 'בוחן' as Moed B, and normalize
        // Page 22's `11(בוחן 1)` / `12(בוחן 2)` codes to match Gezer's `בוחן 1` / `בוחן 2`!)
        if (trimmed.contains("בוחן") ||
            trimmed.contains("בחן") ||
            trimmed.contains("אמצע") ||
            trimmed.contains("midterm", ignoreCase = true) ||
            trimmed.contains("quiz", ignoreCase = true)
        ) {
            val numAfterKeyword = midtermNumAfterKeywordRegex.find(trimmed)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            val leadingCode = leadingNumRegex.find(trimmed)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            val anyNum = moedNumRegex.find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val midNum = numAfterKeyword
                ?: when {
                    moedALetterRegex.containsMatchIn(trimmed) -> 1
                    moedBLetterRegex.containsMatchIn(trimmed) -> 2
                    moedCLetterRegex.containsMatchIn(trimmed) -> 3
                    leadingCode != null && leadingCode in 11..19 -> leadingCode - 10
                    leadingCode != null && leadingCode in 1..9 -> leadingCode
                    anyNum != null && anyNum in 11..19 -> anyNum - 10
                    else -> anyNum
                }
            val label = when {
                midNum != null -> "בוחן $midNum"
                trimmed.contains("אמצע") -> "בוחן אמצע"
                else -> "בוחן"
            }
            return ClassifiedSitting(
                type = Bgu4uSittingType.MIDTERM,
                moedNumber = null,
                midtermNumber = midNum,
                displayLabelHe = label,
            )
        }

        // 2. Moed C / Special (Gezer labels Moed 3 as "מיוחד")
        val leadingNum = Regex("""^(\d+)""").find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val standaloneNum = Regex("""\b([1-4])\b""").find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val parsedMoedNum = leadingNum ?: standaloneNum

        if (trimmed.contains("מיוחד") ||
            moedCLetterRegex.containsMatchIn(trimmed) ||
            parsedMoedNum == 3
        ) {
            return ClassifiedSitting(
                type = Bgu4uSittingType.MOED_C,
                moedNumber = 3,
                midtermNumber = null,
                displayLabelHe = "מועד ג'",
            )
        }

        // 3. Moed D
        if (moedDLetterRegex.containsMatchIn(trimmed) || parsedMoedNum == 4) {
            return ClassifiedSitting(
                type = Bgu4uSittingType.MOED_D,
                moedNumber = 4,
                midtermNumber = null,
                displayLabelHe = "מועד ד'",
            )
        }

        // 4. Moed A
        if (moedALetterRegex.containsMatchIn(trimmed) || parsedMoedNum == 1) {
            return ClassifiedSitting(
                type = Bgu4uSittingType.MOED_A,
                moedNumber = 1,
                midtermNumber = null,
                displayLabelHe = "מועד א'",
            )
        }

        // 5. Moed B
        if (moedBLetterRegex.containsMatchIn(trimmed) || parsedMoedNum == 2) {
            return ClassifiedSitting(
                type = Bgu4uSittingType.MOED_B,
                moedNumber = 2,
                midtermNumber = null,
                displayLabelHe = "מועד ב'",
            )
        }

        return ClassifiedSitting(
            type = Bgu4uSittingType.OTHER,
            moedNumber = null,
            midtermNumber = null,
            displayLabelHe = trimmed,
        )
    }

    fun parsePage22ExamRows(html: String): List<ParsedPage22ExamRow> {
        val doc = Jsoup.parse(html)
        val table = doc.selectFirst("table#my_published_grades")
            ?: doc.selectFirst("#my_published_grades table")
            ?: doc.select("table").firstOrNull { it.selectFirst("a[href*=DAEvent]") != null }
            ?: return emptyList()
        val bodyRows = table.select("tbody tr").ifEmpty {
            table.select("tr").filter { it.selectFirst("th[scope=col]") == null && it.closest("thead") == null }
        }
        val results = ArrayList<ParsedPage22ExamRow>(bodyRows.size)
        for (row in bodyRows) {
            val cells = row.select("> td, > th")
            if (cells.size < 4) continue

            val moedLabel = cells.getOrNull(0)?.text()?.trim().orEmpty()
            if (moedLabel.isEmpty()) continue
            val classified = classifySittingLabel(moedLabel)

            val examDate = cells.getOrNull(1)?.text()?.trim()?.takeIf { it.isNotEmpty() }
            val examGrade = cells.getOrNull(2)?.text()?.trim()?.toDoubleOrNull()
            val finalGrade = cells.getOrNull(3)?.text()?.trim()?.toDoubleOrNull()

            val examDistId = extractDaEventId(cells.getOrNull(4), expectedType = 1, requireVisibleText = true)
                ?: extractDaEventId(row, expectedType = 1, requireVisibleText = true)
            val finalDistId = extractDaEventId(cells.getOrNull(5), expectedType = 2, requireVisibleText = true)
                ?: extractDaEventId(row, expectedType = 2, requireVisibleText = true)
            val hiddenDistId = extractDaEventId(row, expectedType = 1, requireVisibleText = false)
                ?: extractDaEventId(row, expectedType = 2, requireVisibleText = false)

            val noteCell = cells.getOrNull(6)
            val noteHref = noteCell?.select("a")?.firstNotNullOfOrNull { a ->
                alertTextRegex.find(a.attr("href"))?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
            }
            val plainNote = noteCell?.text()?.trim()?.takeIf { it.isNotEmpty() }

            results.add(
                ParsedPage22ExamRow(
                    moedLabel = moedLabel,
                    moedNumber = classified.moedNumber,
                    sittingType = classified.type,
                    midtermNumber = classified.midtermNumber,
                    examDate = examDate,
                    examGrade = examGrade,
                    finalGrade = finalGrade,
                    examDistributionId = examDistId,
                    finalDistributionId = finalDistId,
                    hiddenDistributionId = hiddenDistId,
                    lecturerNote = noteHref ?: plainNote,
                ),
            )
        }
        return results
    }

    private fun extractDaEventId(
        container: org.jsoup.nodes.Element?,
        expectedType: Int,
        requireVisibleText: Boolean = true,
    ): String? {
        if (container == null) return null
        val anchors = container.select("a")
        for (anchor in anchors) {
            val href = anchor.attr("href")
            if (!href.contains("DAEvent", ignoreCase = true)) continue
            if (requireVisibleText && anchor.text().trim().isEmpty()) continue
            val match = daEventRegex.find(href) ?: continue
            val id = match.groupValues[1]
            val type = match.groupValues[2].toIntOrNull()
            if (type == expectedType) return id
        }
        return null
    }

    fun parsePage35Html(html: String, type: Int): ParsedPage35Page {
        val doc = Jsoup.parse(html)
        val courseDetails = doc.selectFirst("#P35_COURSE_DETAILS")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val examDate = doc.selectFirst("#P35_EXAM_DATE")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val dataDate = doc.selectFirst("#P35_SYSDATE")?.text()?.trim()?.takeIf { it.isNotEmpty() }

        val avgSelector = if (type == 2) "#P35_AVG_FINAL_1" else "#P35_AVG_1"
        val stdSelector = if (type == 2) "#P35_STD_FINAL_1" else "#P35_STD_1"
        val mean = doc.selectFirst(avgSelector)?.text()?.trim()?.toDoubleOrNull()
            ?: doc.selectFirst("#P35_AVG_1")?.text()?.trim()?.toDoubleOrNull()
            ?: doc.selectFirst("#P35_AVG_FINAL_1")?.text()?.trim()?.toDoubleOrNull()
        val stdDev = doc.selectFirst(stdSelector)?.text()?.trim()?.toDoubleOrNull()
            ?: doc.selectFirst("#P35_STD_1")?.text()?.trim()?.toDoubleOrNull()
            ?: doc.selectFirst("#P35_STD_FINAL_1")?.text()?.trim()?.toDoubleOrNull()

        val salt = doc.selectFirst("input#pSalt")?.attr("value")?.takeIf { it.isNotBlank() }
        val scriptsText = doc.select("script").joinToString("\n") { it.data() }
        val chartAjaxId = extractRegionPluginAjaxIdentifier(scriptsText)
            ?: extractForwardAjaxIdentifier(scriptsText, "jetChart", maxWindow = 12_000)
            ?: extractForwardAjaxIdentifier(scriptsText, "R999602730319569417", maxWindow = 12_000)
            ?: extractRegionPluginAjaxIdentifier(html)
            ?: extractForwardAjaxIdentifier(html, "jetChart", maxWindow = 12_000)
            ?: extractForwardAjaxIdentifier(html, "R999602730319569417", maxWindow = 12_000)

        return ParsedPage35Page(
            courseDetails = courseDetails,
            examDate = examDate,
            dataDate = dataDate,
            mean = mean,
            stdDev = stdDev,
            salt = salt,
            chartAjaxIdentifier = chartAjaxId,
        )
    }

    /**
     * Parses Oracle JET bar chart JSON returned by `POST /apex/wwv_flow.ajax` on Page 35,
     * normalizing onto the 10 canonical BGU grade buckets (`0-55` .. `94<`) and zero-filling
     * omitted buckets.
     */
    fun parsePage35ChartJson(
        jsonText: String,
        pageMeta: ParsedPage35Page? = null,
        courseCode: String? = null,
        courseName: String? = null,
        year: Int? = null,
        semester: Int? = null,
        termLabel: String? = null,
    ): ParsedGradeDistribution? {
        val root = runCatching { json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null
        val seriesArr = root["series"]?.jsonArray ?: return null
        val firstSeries = seriesArr.firstOrNull()?.jsonObject ?: return null
        val items = firstSeries["items"]?.jsonArray ?: return null

        val countsByLabel = HashMap<String, Int>()
        for (itemEl in items) {
            val obj = itemEl as? JsonObject ?: continue
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: continue
            val value = obj["value"]?.jsonPrimitive?.intOrNull
                ?: obj["value"]?.jsonPrimitive?.doubleOrNull?.toInt()
                ?: continue
            countsByLabel[normalizeBucketLabel(name)] = value.coerceAtLeast(0)
        }
        if (countsByLabel.isEmpty()) return null

        val normalizedBuckets = normalizeBuckets(countsByLabel)
        val total = normalizedBuckets.sumOf { it.count }
        if (total <= 0) return null
        return ParsedGradeDistribution(
            courseCode = courseCode,
            courseName = courseName ?: pageMeta?.courseDetails,
            year = year,
            semester = semester,
            termLabel = termLabel,
            buckets = normalizedBuckets,
            totalExaminees = total,
            mean = pageMeta?.mean,
            stdDev = pageMeta?.stdDev,
            examDate = pageMeta?.examDate,
            dataDate = pageMeta?.dataDate,
        )
    }

    fun parseGeneratePdfForm(html: String): ParsedGeneratePdfForm? {
        if (html.contains("Session expired", ignoreCase = true)) return null
        val doc = Jsoup.parse(html)
        val form = doc.selectFirst("form#generatedform")
            ?: doc.selectFirst("form[action*=rwservlet]")
            ?: return null
        val action = form.attr("action").trim()
        if (action.isEmpty()) return null

        val fields = LinkedHashMap<String, String>()
        for (input in form.select("input")) {
            val name = input.attr("name").trim()
            if (name.isNotEmpty()) {
                fields[name] = input.attr("value")
            }
        }
        if (fields.isEmpty()) return null
        return ParsedGeneratePdfForm(action = action, fields = fields)
    }

    fun extractRegionPluginAjaxIdentifier(text: String): String? {
        val matches = regionPluginAjaxIdRegex.findAll(text).toList()
        if (matches.isEmpty()) return null
        // Prefer the REGION TYPE token closest to jetChart / R999602730319569417 if multiple exist
        val preferred = matches.firstOrNull { match ->
            val start = (match.range.first - 6_000).coerceAtLeast(0)
            val before = text.substring(start, match.range.first)
            before.contains("jetChart", ignoreCase = true) ||
                before.contains("R999602730319569417") ||
                before.contains("ojChart", ignoreCase = true)
        } ?: matches.first()
        return unescapeJsonStrings(preferred.groupValues[1])
    }

    fun extractForwardAjaxIdentifier(
        html: String,
        anchor: String,
        maxWindow: Int = 1_200,
    ): String? {
        var idx = html.indexOf(anchor)
        while (idx >= 0) {
            val end = (idx + maxWindow).coerceAtMost(html.length)
            val window = html.substring(idx, end)
            val match = ajaxIdRegex.find(window)
            if (match != null) {
                return unescapeJsonStrings(match.groupValues[1])
            }
            idx = html.indexOf(anchor, idx + anchor.length)
        }
        return null
    }

    fun normalizeBuckets(countsByLabel: Map<String, Int>): List<GradeDistributionBucket> {
        return CANONICAL_BUCKETS.map { label ->
            GradeDistributionBucket(
                label = label,
                count = countsByLabel[label] ?: 0,
            )
        }
    }

    fun normalizeBucketLabel(raw: String): String {
        val trimmed = raw.trim()
        return when (trimmed) {
            ">94", "95-100", "95+" -> "94<"
            else -> trimmed
        }
    }

    fun isValidPdfBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 5) return false
        val scanLimit = bytes.size.coerceAtMost(64)
        var i = 0
        // Skip optional UTF-8 BOM or leading ASCII whitespace
        if (scanLimit >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            i = 3
        }
        while (i < scanLimit && (bytes[i] == ' '.code.toByte() || bytes[i] == '\r'.code.toByte() || bytes[i] == '\n'.code.toByte() || bytes[i] == '\t'.code.toByte())) {
            i++
        }
        return i + 5 <= bytes.size &&
            bytes[i] == '%'.code.toByte() &&
            bytes[i + 1] == 'P'.code.toByte() &&
            bytes[i + 2] == 'D'.code.toByte() &&
            bytes[i + 3] == 'F'.code.toByte() &&
            bytes[i + 4] == '-'.code.toByte()
    }

    fun unescapeJsonStrings(input: String): String {
        if (!input.contains('\\')) return input
        var out = unicodeEscapeRegex.replace(input) { match ->
            val codePoint = match.groupValues[1].toInt(16)
            codePoint.toChar().toString()
        }
        out = out.replace("\\/", "/")
        return out
    }

    private fun decodeHtmlAmpersand(raw: String): String = raw.replace("&amp;", "&")
}
