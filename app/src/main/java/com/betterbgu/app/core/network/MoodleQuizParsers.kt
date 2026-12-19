package com.betterbgu.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.util.Locale
import kotlin.math.abs

enum class QuizDisplayState {
    IN_PROGRESS,
    DUE_SOON,
    UPCOMING,
    OPEN,
    NOT_YET_OPEN,
    COMPLETED,
    GRADED,
    CLOSED,
}

data class ParsedQuiz(
    val quizId: Long,
    val cmId: Long,
    val courseId: Long,
    val courseName: String,
    val name: String,
    val introHtml: String,
    val introAttachments: List<AnnouncementAttachment>,
    val timeOpenMs: Long,
    val timeCloseMs: Long,
    val timeLimitSec: Int,
    val overdueHandling: String,
    val gracePeriodSec: Int,
    val maxAttempts: Int,
    val gradeMethod: Int,
    val maxGrade: Double,
    val sumGrades: Double,
    val hasQuestions: Boolean,
    val hasPassword: Boolean,
    val quizUrl: String,
)

@Serializable
data class QuizAttemptSummary(
    val attemptId: Long,
    val attemptNumber: Int,
    val state: String,
    val timeStartMs: Long,
    val timeFinishMs: Long,
    val timeModifiedMs: Long,
    val sumGrades: Double? = null,
    val scaledGradeFormatted: String = "",
)

data class ParsedQuizBestGrade(
    val hasGrade: Boolean,
    val grade: Double?,
    val gradeFormatted: String,
)

data class ParsedQuizAccessInfo(
    val canAttempt: Boolean,
    val canReviewMyAttempts: Boolean,
    val accessRules: List<String>,
    val preventAccessReasons: List<String>,
)

data class ParsedQuizStatus(
    val attempts: List<QuizAttemptSummary>,
    val bestGradeRaw: Double?,
    val bestGradeFormatted: String,
    val accessInfo: ParsedQuizAccessInfo? = null,
    val introHtmlFallback: String? = null,
)

@Serializable
data class ParsedQuizChoice(
    val labelHtml: String,
    val isSelected: Boolean = false,
    val isCorrect: Boolean? = null,
    val feedbackHtml: String = "",
)

@Serializable
data class ParsedQuizMatchPair(
    val promptHtml: String,
    val selectedAnswer: String = "",
    val isCorrect: Boolean? = null,
)

@Serializable
data class ParsedQuizQuestion(
    val slot: Int,
    val number: String,
    val type: String,
    val status: String,
    val stateClass: String,
    val markText: String,
    val maxMark: Double?,
    val promptHtml: String,
    val choices: List<ParsedQuizChoice> = emptyList(),
    val textResponse: String? = null,
    val essayResponseHtml: String = "",
    val matchPairs: List<ParsedQuizMatchPair> = emptyList(),
    val specificFeedbackHtml: String = "",
    val generalFeedbackHtml: String = "",
    val rightAnswerHtml: String = "",
    val graderCommentHtml: String = "",
    val rawFallbackHtml: String = "",
)

data class ParsedQuizAttemptPayload(
    val attemptId: Long,
    val attemptNumber: Int,
    val state: String,
    val isReview: Boolean,
    val gradeFormatted: String,
    val overallFeedbackHtml: String,
    val nextPage: Int,
    val questions: List<ParsedQuizQuestion>,
)

/**
 * Pure JVM parsers and display rules for Moodle 4.5 (`MOODLE_405_STABLE`) Quizzes (`mod_quiz`) —
 * strictly read-only (overview, attempts, access rules, review & in-progress question rendering,
 * plus Boost HTML fallbacks).
 */
object MoodleQuizParsers {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Parses `mod_quiz_get_quizzes_by_courses` JSON response.
     */
    fun parseQuizzesByCoursesJson(
        rawJson: String,
        baseUrl: String,
        courseNamesById: Map<Long, String> = emptyMap(),
        requestedCourseIds: List<Long>,
    ): Map<Long, List<ParsedQuiz>> {
        val response = DeadlineResponse(rawJson, "quizzes", requestedCourseIds)
        val normalizedBase = baseUrl.trimEnd('/')
        // This endpoint returns one flat array, including no rows for a course with no quizzes.
        val byCourse = response.eligibleCourses.associateWith { mutableListOf<ParsedQuiz>() }
        val seenIds = mutableSetOf<Long>()
        for (el in response.rows) {
            val obj = el as? JsonObject ?: throw IncompleteDeadlineResponse("invalid_quiz_row")
            val courseId = obj.deadlineId("course", "invalid_quiz_row")
            if (courseId !in requestedCourseIds) throw IncompleteDeadlineResponse("invalid_quiz_row")
            val result = byCourse[courseId] ?: continue
            val quizId = obj.deadlineId("id", "invalid_quiz_row")
            if (!seenIds.add(quizId)) throw IncompleteDeadlineResponse("invalid_quiz_row")
            val cmId = obj.longField("coursemodule") ?: 0L
            val visible = obj.intField("visible") ?: 1
            if (visible == 0) continue

            val name = decodeHtmlEntities(obj.strField("name").orEmpty()).trim()
                .ifBlank { "Quiz #$quizId" }
            val introHtml = obj.strField("intro").orEmpty().trim()
            val introAttachments = parseExternalFiles(obj["introfiles"] as? JsonArray)
            val timeOpenMs = (obj.longField("timeopen") ?: 0L).coerceAtLeast(0L) * 1000L
            val timeCloseMs = (obj.longField("timeclose") ?: 0L).coerceAtLeast(0L) * 1000L
            val timeLimitSec = (obj.intField("timelimit") ?: 0).coerceAtLeast(0)
            val overdueHandling = obj.strField("overduehandling").orEmpty().trim()
            val gracePeriodSec = (obj.intField("graceperiod") ?: 0).coerceAtLeast(0)
            val maxAttempts = (obj.intField("attempts") ?: 0).coerceAtLeast(0)
            val gradeMethod = obj.intField("grademethod") ?: 1
            val maxGrade = obj.doubleField("grade") ?: 0.0
            val sumGrades = obj.doubleField("sumgrades") ?: 0.0
            val hasQuestions = (obj.intField("hasquestions") ?: 1) != 0
            val hasPassword = !obj.strField("password").isNullOrBlank()
            val quizUrl = if (cmId > 0L) {
                "$normalizedBase/mod/quiz/view.php?id=$cmId"
            } else {
                "$normalizedBase/mod/quiz/view.php?q=$quizId"
            }

            result += ParsedQuiz(
                quizId = quizId,
                cmId = cmId,
                courseId = courseId,
                courseName = courseNamesById[courseId].orEmpty(),
                name = name,
                introHtml = introHtml,
                introAttachments = introAttachments,
                timeOpenMs = timeOpenMs,
                timeCloseMs = timeCloseMs,
                timeLimitSec = timeLimitSec,
                overdueHandling = overdueHandling,
                gracePeriodSec = gracePeriodSec,
                maxAttempts = maxAttempts,
                gradeMethod = gradeMethod,
                maxGrade = maxGrade,
                sumGrades = sumGrades,
                hasQuestions = hasQuestions,
                hasPassword = hasPassword,
                quizUrl = quizUrl,
            )
        }
        return byCourse
    }

    /**
     * Parses `mod_quiz_get_user_attempts` JSON response.
     */
    fun parseUserAttemptsJson(
        rawJson: String,
        maxGrade: Double = 0.0,
        sumGradesMax: Double = 0.0,
    ): List<QuizAttemptSummary> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr = root["attempts"] as? JsonArray ?: return emptyList()
        val result = mutableListOf<QuizAttemptSummary>()
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val attemptId = obj.longField("id") ?: continue
            val preview = obj.intField("preview") ?: 0
            if (preview != 0) continue

            val attemptNumber = obj.intField("attempt") ?: (result.size + 1)
            val state = obj.strField("state").orEmpty().trim().lowercase(Locale.ROOT)
            val timeStartMs = (obj.longField("timestart") ?: 0L).coerceAtLeast(0L) * 1000L
            val timeFinishMs = (obj.longField("timefinish") ?: 0L).coerceAtLeast(0L) * 1000L
            val timeModifiedMs = (obj.longField("timemodified") ?: 0L).coerceAtLeast(0L) * 1000L
            val rawSum = obj.doubleField("sumgrades")
            val formatted = formatAttemptScore(rawSum, maxGrade, sumGradesMax)

            result += QuizAttemptSummary(
                attemptId = attemptId,
                attemptNumber = attemptNumber,
                state = state,
                timeStartMs = timeStartMs,
                timeFinishMs = timeFinishMs,
                timeModifiedMs = timeModifiedMs,
                sumGrades = rawSum,
                scaledGradeFormatted = formatted,
            )
        }
        return result.sortedBy { it.attemptNumber }
    }

    /**
     * Parses `mod_quiz_get_user_best_grade` JSON response.
     */
    fun parseUserBestGradeJson(
        rawJson: String,
        maxGrade: Double = 0.0,
    ): ParsedQuizBestGrade {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return ParsedQuizBestGrade(hasGrade = false, grade = null, gradeFormatted = "")
        val hasGrade = root.boolField("hasgrade") ?: false
        val grade = if (hasGrade) root.doubleField("grade") else null
        val formatted = if (hasGrade && grade != null) {
            if (maxGrade > 0.0) {
                "${formatNumber(grade)} / ${formatNumber(maxGrade)}"
            } else {
                formatNumber(grade)
            }
        } else {
            ""
        }
        return ParsedQuizBestGrade(
            hasGrade = hasGrade && grade != null,
            grade = grade,
            gradeFormatted = formatted,
        )
    }

    /**
     * Parses `mod_quiz_get_quiz_access_information` JSON response.
     */
    fun parseQuizAccessInfoJson(rawJson: String): ParsedQuizAccessInfo {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return ParsedQuizAccessInfo(
                canAttempt = false,
                canReviewMyAttempts = true,
                accessRules = emptyList(),
                preventAccessReasons = emptyList(),
            )
        val canAttempt = root.boolField("canattempt") ?: false
        val canReview = root.boolField("canreviewmyattempts") ?: true
        val accessRules = (root["accessrules"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.filter { it.isNotBlank() }
            ?.map { Jsoup.parse(it).text().trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val preventReasons = (root["preventaccessreasons"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.filter { it.isNotBlank() }
            ?.map { Jsoup.parse(it).text().trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        return ParsedQuizAccessInfo(
            canAttempt = canAttempt,
            canReviewMyAttempts = canReview,
            accessRules = accessRules,
            preventAccessReasons = preventReasons,
        )
    }

    /**
     * Parses `mod_quiz_get_attempt_review` JSON response (`page = -1` returns all questions).
     */
    fun parseAttemptReviewJson(
        rawJson: String,
        baseUrl: String,
        maxGrade: Double = 0.0,
    ): ParsedQuizAttemptPayload? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        val attemptObj = root["attempt"] as? JsonObject
        val attemptId = attemptObj?.longField("id") ?: 0L
        val attemptNumber = attemptObj?.intField("attempt") ?: 1
        val state = attemptObj?.strField("state").orEmpty().trim().lowercase(Locale.ROOT).ifBlank { "finished" }
        val rawGradeStr = root.strField("grade").orEmpty().trim()
        val gradeFormatted = when {
            rawGradeStr.isBlank() || rawGradeStr == "-" -> ""
            maxGrade > 0.0 && !rawGradeStr.contains("/") -> "$rawGradeStr / ${formatNumber(maxGrade)}"
            else -> rawGradeStr
        }

        val additionalArr = root["additionaldata"] as? JsonArray
        val feedbackParts = mutableListOf<String>()
        if (additionalArr != null) {
            for (el in additionalArr) {
                val item = el as? JsonObject ?: continue
                val id = item.strField("id").orEmpty().lowercase(Locale.ROOT)
                val title = item.strField("title").orEmpty().trim()
                val content = item.strField("content").orEmpty().trim()
                if (content.isBlank()) continue
                if (id.contains("feedback") || title.contains("feedback", ignoreCase = true) || title.contains("משוב")) {
                    feedbackParts += content
                }
            }
        }

        val questions = parseQuestionsArray(root["questions"] as? JsonArray, baseUrl)
        return ParsedQuizAttemptPayload(
            attemptId = attemptId,
            attemptNumber = attemptNumber,
            state = state,
            isReview = true,
            gradeFormatted = gradeFormatted,
            overallFeedbackHtml = feedbackParts.joinToString("\n"),
            nextPage = -1,
            questions = questions,
        )
    }

    /**
     * Parses `mod_quiz_get_attempt_data` JSON response (strictly read-only for an already-started attempt).
     */
    fun parseAttemptDataJson(
        rawJson: String,
        baseUrl: String,
    ): ParsedQuizAttemptPayload? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        val attemptObj = root["attempt"] as? JsonObject
        val attemptId = attemptObj?.longField("id") ?: 0L
        val attemptNumber = attemptObj?.intField("attempt") ?: 1
        val state = attemptObj?.strField("state").orEmpty().trim().lowercase(Locale.ROOT).ifBlank { "inprogress" }
        val nextPage = root.intField("nextpage") ?: -1
        val questions = parseQuestionsArray(root["questions"] as? JsonArray, baseUrl)
        return ParsedQuizAttemptPayload(
            attemptId = attemptId,
            attemptNumber = attemptNumber,
            state = state,
            isReview = false,
            gradeFormatted = "",
            overallFeedbackHtml = "",
            nextPage = nextPage,
            questions = questions,
        )
    }

    private fun parseQuestionsArray(
        arr: JsonArray?,
        baseUrl: String,
    ): List<ParsedQuizQuestion> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ParsedQuizQuestion>()
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val slot = obj.intField("slot") ?: (out.size + 1)
            val number = obj.strField("number").orEmpty().trim().ifBlank { slot.toString() }
            val type = obj.strField("type").orEmpty().trim().lowercase(Locale.ROOT)
            val status = obj.strField("status").orEmpty().trim()
            val stateClass = obj.strField("state").orEmpty().trim().lowercase(Locale.ROOT)
            val markStr = obj.strField("mark").orEmpty().trim()
            val maxMark = obj.doubleField("maxmark")
            val markText = when {
                markStr.isNotBlank() && maxMark != null && maxMark > 0.0 -> "$markStr / ${formatNumber(maxMark)}"
                markStr.isNotBlank() -> markStr
                maxMark != null && maxMark > 0.0 -> "Marked out of ${formatNumber(maxMark)}"
                else -> ""
            }
            val html = obj.strField("html").orEmpty()
            out += parseQuestionHtml(
                slot = slot,
                number = number,
                type = type,
                status = status,
                stateClass = stateClass,
                markText = markText,
                maxMark = maxMark,
                html = html,
                baseUrl = baseUrl,
            )
        }
        return out.sortedBy { it.slot }
    }

    /**
     * Parses a Moodle Boost `<div class="que ...">` question HTML fragment into structured,
     * read-only native question fields while preserving rich HTML for prompts and feedback.
     */
    fun parseQuestionHtml(
        slot: Int,
        number: String,
        type: String,
        status: String,
        stateClass: String,
        markText: String,
        maxMark: Double?,
        html: String,
        baseUrl: String,
    ): ParsedQuizQuestion {
        if (html.isBlank()) {
            return ParsedQuizQuestion(
                slot = slot,
                number = number,
                type = type,
                status = status,
                stateClass = stateClass,
                markText = markText,
                maxMark = maxMark,
                promptHtml = "",
            )
        }

        val doc = Jsoup.parseBodyFragment(html, baseUrl)
        // Strip scripts, styles, hidden inputs, and screen-reader-only helpers
        doc.select("script, style, noscript, input[type=hidden], .accesshide, .sr-only, .visually-hidden, .questionflag").remove()

        val queEl = doc.selectFirst("div.que") ?: doc.body()
        val inferredType = type.ifBlank { extractQuestionTypeFromClasses(queEl.classNames()) }
        val inferredState = stateClass.ifBlank { extractQuestionStateFromClasses(queEl.classNames()) }
        val inferredNumber = number.ifBlank {
            queEl.selectFirst(".info .no .qno")?.text()?.trim()
                ?: queEl.selectFirst(".info .no")?.text()?.replace(Regex("[^0-9]"), "")?.trim()
                ?: slot.toString()
        }
        val inferredStatus = status.ifBlank {
            queEl.selectFirst(".info .state")?.text()?.trim().orEmpty()
        }
        val inferredMark = markText.ifBlank {
            queEl.selectFirst(".info .grade")?.text()?.trim().orEmpty()
        }

        val formulation = queEl.selectFirst(".content .formulation") ?: queEl.selectFirst(".formulation")
        val promptEl = formulation?.selectFirst(".qtext")
        val promptHtml = promptEl?.html()?.trim().orEmpty()

        // Extract multiple-choice / true-false options
        val choices = mutableListOf<ParsedQuizChoice>()
        val answerContainer = formulation?.selectFirst(".ablock .answer") ?: formulation?.selectFirst(".answer")
        if (answerContainer != null && answerContainer.tagName().lowercase(Locale.ROOT) != "table") {
            val inputs = answerContainer.select("input[type=radio], input[type=checkbox]")
            for (input in inputs) {
                val rowEl = findChoiceRowContainer(input, answerContainer)
                val isSelected = input.hasAttr("checked")
                val rowClasses = rowEl.classNames().map { it.lowercase(Locale.ROOT) }.toSet()
                val isCorrect: Boolean? = when {
                    "correct" in rowClasses || rowEl.selectFirst(".fa-check, .text-success, i[title=Correct]") != null -> true
                    "incorrect" in rowClasses || rowEl.selectFirst(".fa-remove, .fa-times, .text-danger, i[title=Incorrect]") != null -> false
                    else -> null
                }
                val choiceFeedback = rowEl.selectFirst(".specificfeedback")?.html()?.trim().orEmpty()
                val labelClone = rowEl.clone()
                labelClone.select("input, .specificfeedback, i.icon, .fa").remove()
                val labelHtml = labelClone.html().trim()
                if (labelHtml.isNotBlank() || labelClone.text().isNotBlank()) {
                    choices += ParsedQuizChoice(
                        labelHtml = labelHtml,
                        isSelected = isSelected,
                        isCorrect = isCorrect,
                        feedbackHtml = choiceFeedback,
                    )
                }
            }
        }

        // Extract matching table rows
        val matchPairs = mutableListOf<ParsedQuizMatchPair>()
        if (answerContainer != null && (inferredType == "match" || answerContainer.tagName().lowercase(Locale.ROOT) == "table" || answerContainer.selectFirst("table.answer") != null)) {
            val table = if (answerContainer.tagName().lowercase(Locale.ROOT) == "table") {
                answerContainer
            } else {
                answerContainer.selectFirst("table.answer")
            }
            val rows = table?.select("tr").orEmpty()
            for (row in rows) {
                val promptCell = row.selectFirst("td.text") ?: row.select("td").firstOrNull() ?: continue
                val controlCell = row.selectFirst("td.control") ?: row.select("td").getOrNull(1)
                val selectedOption = controlCell?.selectFirst("select option[selected]")?.text()?.trim()
                    ?: controlCell?.selectFirst("select")?.selectFirst("option")?.takeIf { it.attr("value").isNotBlank() }?.text()?.trim()
                    ?: controlCell?.clone()?.apply { select("select, i.icon, .fa").remove() }?.text()?.trim()
                    ?: ""
                val controlClasses = (controlCell?.classNames().orEmpty() + row.classNames()).map { it.lowercase(Locale.ROOT) }.toSet()
                val isCorrect: Boolean? = when {
                    "correct" in controlClasses || controlCell?.selectFirst(".fa-check, .text-success") != null -> true
                    "incorrect" in controlClasses || controlCell?.selectFirst(".fa-remove, .fa-times, .text-danger") != null -> false
                    else -> null
                }
                matchPairs += ParsedQuizMatchPair(
                    promptHtml = promptCell.html().trim(),
                    selectedAnswer = selectedOption,
                    isCorrect = isCorrect,
                )
            }
        }

        // Extract short answer / numerical / text input response
        var textResponse: String? = null
        if (choices.isEmpty() && matchPairs.isEmpty() && formulation != null) {
            val textInputs = formulation.select("input[type=text], input[type=number], input:not([type])")
            val values = textInputs.mapNotNull { it.attr("value").trim().takeIf { v -> v.isNotBlank() } }
            if (values.isNotEmpty()) {
                textResponse = values.joinToString(" · ")
            } else {
                // Gapselect / inline dropdowns
                val selects = formulation.select("select")
                if (selects.isNotEmpty()) {
                    val picked = selects.mapNotNull { sel ->
                        sel.selectFirst("option[selected]")?.text()?.trim()?.takeIf { it.isNotBlank() }
                    }
                    if (picked.isNotEmpty()) {
                        textResponse = picked.joinToString(" · ")
                    }
                }
            }
        }

        // Extract essay response (either rendered review div or textarea)
        val essayDiv = formulation?.selectFirst(".qtype_essay_response")
        val essayTextarea = formulation?.selectFirst("textarea")
        val essayResponseHtml = when {
            essayDiv != null -> essayDiv.html().trim()
            essayTextarea != null && essayTextarea.text().isNotBlank() ->
                "<p>${Jsoup.parse(essayTextarea.text()).text()}</p>"
            else -> ""
        }

        // Outcome & feedback blocks
        val outcome = queEl.selectFirst(".content .outcome") ?: queEl.selectFirst(".outcome")
        val specificFeedbackHtml = outcome?.selectFirst(".specificfeedback")?.html()?.trim().orEmpty()
        val generalFeedbackHtml = outcome?.selectFirst(".generalfeedback")?.html()?.trim().orEmpty()
        val rightAnswerHtml = outcome?.selectFirst(".rightanswer")?.html()?.trim().orEmpty()
        val graderCommentHtml = queEl.selectFirst(".content .comment")?.html()?.trim()
            ?: queEl.selectFirst(".comment")?.html()?.trim().orEmpty()

        // Fallback HTML if a custom plugin question type didn't use standard `.qtext`
        val rawFallbackHtml = if (promptHtml.isBlank() && choices.isEmpty() && matchPairs.isEmpty() &&
            textResponse.isNullOrBlank() && essayResponseHtml.isBlank()
        ) {
            formulation?.html()?.trim() ?: queEl.selectFirst(".content")?.html()?.trim().orEmpty()
        } else {
            ""
        }

        return ParsedQuizQuestion(
            slot = slot,
            number = inferredNumber,
            type = inferredType,
            status = inferredStatus,
            stateClass = inferredState,
            markText = inferredMark,
            maxMark = maxMark,
            promptHtml = promptHtml,
            choices = choices,
            textResponse = textResponse,
            essayResponseHtml = essayResponseHtml,
            matchPairs = matchPairs,
            specificFeedbackHtml = specificFeedbackHtml,
            generalFeedbackHtml = generalFeedbackHtml,
            rightAnswerHtml = rightAnswerHtml,
            graderCommentHtml = graderCommentHtml,
            rawFallbackHtml = rawFallbackHtml,
        )
    }

    /**
     * HTML fallback: parses quiz activities from `/course/view.php?id=<courseId>`.
     */
    fun parseQuizzesFromCourseHtml(
        html: String,
        courseId: Long,
        courseName: String,
        baseUrl: String,
    ): List<ParsedQuiz> {
        val doc = Jsoup.parse(html, baseUrl)
        val normalizedBase = baseUrl.trimEnd('/')
        val seen = linkedSetOf<Long>()
        val out = mutableListOf<ParsedQuiz>()

        val nodes = doc.select("li.activity.modtype_quiz, div.activity.modtype_quiz")
        for (node in nodes) {
            val link = node.selectFirst("""a[href*="/mod/quiz/view.php"]""") ?: continue
            val href = link.absUrl("href").ifBlank { resolveUrl(normalizedBase, link.attr("href")) }
            val cmId = extractQueryLong(href, "id")
                ?: node.attr("data-id").toLongOrNull()
                ?: node.id().removePrefix("module-").toLongOrNull()
                ?: continue
            if (cmId <= 0L || !seen.add(cmId)) continue

            val titleEl = link.selectFirst(".instancename") ?: link
            val titleClone = titleEl.clone().apply { select(".accesshide").remove() }
            val name = titleClone.text().trim().ifBlank { "Quiz #$cmId" }
            val introHtml = node.selectFirst(".contentafterlink, .description")?.html()?.trim().orEmpty()

            out += ParsedQuiz(
                quizId = cmId, // Placeholder until REST provides instance id
                cmId = cmId,
                courseId = courseId,
                courseName = courseName,
                name = name,
                introHtml = introHtml,
                introAttachments = emptyList(),
                timeOpenMs = 0L,
                timeCloseMs = 0L,
                timeLimitSec = 0,
                overdueHandling = "",
                gracePeriodSec = 0,
                maxAttempts = 0,
                gradeMethod = 1,
                maxGrade = 0.0,
                sumGrades = 0.0,
                hasQuestions = true,
                hasPassword = false,
                quizUrl = "$normalizedBase/mod/quiz/view.php?id=$cmId",
            )
        }
        return out
    }

    /**
     * HTML fallback: parses quiz overview, rules, and attempt summary table from `/mod/quiz/view.php?id=<cmId>`.
     */
    fun parseQuizDetailFromViewHtml(
        html: String,
        baseUrl: String,
    ): ParsedQuizStatus {
        val doc = Jsoup.parse(html, baseUrl)
        val introHtml = doc.selectFirst("#intro, .quizintro, .activity-description")?.html()?.trim()
        val infoLines = doc.select(".quizinfo p").map { it.text().trim() }.filter { it.isNotBlank() }

        val attempts = mutableListOf<QuizAttemptSummary>()
        val rows = doc.select("table.quizattemptsummary tbody tr")
        for ((idx, row) in rows.withIndex()) {
            val cells = row.select("td, th")
            if (cells.isEmpty()) continue
            val reviewLink = row.selectFirst("""a[href*="review.php"], a[href*="attempt.php"]""")
            val href = reviewLink?.absUrl("href").orEmpty()
            val attemptId = extractQueryLong(href, "attempt") ?: (idx + 1).toLong()
            val rowText = row.text().lowercase(Locale.ROOT)
            val state = when {
                href.contains("attempt.php") || rowText.contains("in progress") || rowText.contains("בתהליך") -> "inprogress"
                rowText.contains("never submitted") || rowText.contains("abandoned") -> "abandoned"
                else -> "finished"
            }
            val gradeText = cells.getOrNull(cells.size - 2)?.text()?.trim().orEmpty()
                .takeIf { it.any(Char::isDigit) }.orEmpty()
            attempts += QuizAttemptSummary(
                attemptId = attemptId,
                attemptNumber = idx + 1,
                state = state,
                timeStartMs = 0L,
                timeFinishMs = 0L,
                timeModifiedMs = 0L,
                sumGrades = null,
                scaledGradeFormatted = gradeText,
            )
        }

        val feedbackGrade = doc.selectFirst("#feedback h3, .quizgradefeedback")?.text()?.trim().orEmpty()
        return ParsedQuizStatus(
            attempts = attempts,
            bestGradeRaw = null,
            bestGradeFormatted = feedbackGrade.takeIf { it.any(Char::isDigit) }.orEmpty(),
            accessInfo = ParsedQuizAccessInfo(
                canAttempt = doc.selectFirst(".quizstartbuttondiv button, .quizstartbuttondiv input[type=submit]") != null,
                canReviewMyAttempts = doc.selectFirst("""a[href*="review.php"]""") != null,
                accessRules = infoLines,
                preventAccessReasons = emptyList(),
            ),
            introHtmlFallback = introHtml,
        )
    }

    /**
     * HTML fallback: parses questions from `/mod/quiz/review.php?attempt=<id>&showall=1`
     * or `/mod/quiz/attempt.php?attempt=<id>`.
     */
    fun parseAttemptQuestionsFromHtml(
        html: String,
        attemptId: Long,
        isReview: Boolean,
        baseUrl: String,
    ): ParsedQuizAttemptPayload {
        val doc = Jsoup.parse(html, baseUrl)
        val queNodes = doc.select("div.que")
        val questions = queNodes.mapIndexed { idx, queEl ->
            parseQuestionHtml(
                slot = idx + 1,
                number = "",
                type = "",
                status = "",
                stateClass = "",
                markText = "",
                maxMark = null,
                html = queEl.outerHtml(),
                baseUrl = baseUrl,
            )
        }
        val gradeCell = doc.select("table.quizreviewsummary tr")
            .firstOrNull { tr ->
                val th = tr.selectFirst("th")?.text().orEmpty()
                th.contains("Grade", ignoreCase = true) || th.contains("ציון")
            }
            ?.selectFirst("td")?.text()?.trim().orEmpty()
        val feedbackCell = doc.select("table.quizreviewsummary tr")
            .firstOrNull { tr ->
                val th = tr.selectFirst("th")?.text().orEmpty()
                th.contains("Feedback", ignoreCase = true) || th.contains("משוב")
            }
            ?.selectFirst("td")?.html()?.trim().orEmpty()

        return ParsedQuizAttemptPayload(
            attemptId = attemptId,
            attemptNumber = 1,
            state = if (isReview) "finished" else "inprogress",
            isReview = isReview,
            gradeFormatted = gradeCell,
            overallFeedbackHtml = feedbackCell,
            nextPage = -1,
            questions = questions,
        )
    }

    /**
     * Classifies a quiz's current display state for status pills, filters, and Deadlines.
     */
    fun classifyQuizState(
        hasInProgressAttempt: Boolean,
        attemptCount: Int,
        maxAttempts: Int,
        latestAttemptState: String,
        bestGradeRaw: Double?,
        bestGradeFormatted: String,
        timeOpenMs: Long,
        timeCloseMs: Long,
        nowMs: Long,
    ): QuizDisplayState {
        if (hasInProgressAttempt || latestAttemptState == "inprogress" || latestAttemptState == "overdue") {
            return QuizDisplayState.IN_PROGRESS
        }
        val hasGrade = bestGradeRaw != null || bestGradeFormatted.isNotBlank()
        val hasFinished = latestAttemptState == "finished" || (attemptCount > 0 && hasGrade)
        val isClosed = timeCloseMs in 1L..nowMs
        val attemptsExhausted = maxAttempts > 0 && attemptCount >= maxAttempts

        if (hasGrade && (attemptsExhausted || isClosed || timeCloseMs == 0L || hasFinished)) {
            return QuizDisplayState.GRADED
        }
        if (hasFinished) {
            return QuizDisplayState.COMPLETED
        }
        if (timeOpenMs > nowMs) {
            return QuizDisplayState.NOT_YET_OPEN
        }
        if (isClosed) {
            return QuizDisplayState.CLOSED
        }
        if (timeCloseMs > nowMs) {
            val remainingMs = timeCloseMs - nowMs
            return if (remainingMs <= 48L * 60L * 60L * 1000L) {
                QuizDisplayState.DUE_SOON
            } else {
                QuizDisplayState.UPCOMING
            }
        }
        return QuizDisplayState.OPEN
    }

    fun formatTimeLimit(timeLimitSec: Int): String {
        if (timeLimitSec <= 0) return "Untimed"
        val hours = timeLimitSec / 3600
        val mins = (timeLimitSec % 3600) / 60
        val secs = timeLimitSec % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> if (hours == 1) "1 hour" else "$hours hours"
            mins > 0 && secs > 0 -> "${mins}m ${secs}s"
            mins > 0 -> if (mins == 1) "1 min" else "$mins mins"
            else -> "${secs}s"
        }
    }

    fun formatGradeMethod(gradeMethod: Int): String = when (gradeMethod) {
        1 -> "Highest grade"
        2 -> "Average grade"
        3 -> "First attempt"
        4 -> "Last attempt"
        else -> "Graded"
    }

    fun formatAttemptsSummary(attemptCount: Int, maxAttempts: Int): String = when {
        maxAttempts <= 0 && attemptCount == 0 -> "Unlimited attempts"
        maxAttempts <= 0 -> "$attemptCount attempt${if (attemptCount == 1) "" else "s"} · Unlimited"
        else -> "$attemptCount / $maxAttempts attempt${if (maxAttempts == 1) "" else "s"}"
    }

    fun formatQuestionTypeLabel(type: String): String = when (type.lowercase(Locale.ROOT)) {
        "multichoice" -> "Multiple Choice"
        "truefalse" -> "True / False"
        "shortanswer" -> "Short Answer"
        "numerical" -> "Numerical"
        "essay" -> "Essay"
        "match" -> "Matching"
        "gapselect" -> "Select Missing Words"
        "multianswer" -> "Cloze"
        "calculated", "calculatedsimple", "calculatedmulti" -> "Calculated"
        "ddwtos", "ddimageortext", "ddmarker" -> "Drag & Drop"
        "description" -> "Information"
        "" -> "Question"
        else -> type.replaceFirstChar { it.uppercaseChar() }
    }

    fun formatCloseCountdown(timeCloseMs: Long, nowMs: Long): String {
        if (timeCloseMs <= 0L) return "No close date"
        val diffMs = timeCloseMs - nowMs
        val absMinutes = abs(diffMs) / 60_000L
        val days = absMinutes / (60L * 24L)
        val hours = (absMinutes % (60L * 24L)) / 60L
        val mins = absMinutes % 60L
        val span = when {
            days > 0L -> if (hours > 0L) "${days}d ${hours}h" else "${days}d"
            hours > 0L -> if (mins > 0L) "${hours}h ${mins}m" else "${hours}h"
            absMinutes > 0L -> "${absMinutes}m"
            else -> "<1m"
        }
        return if (diffMs >= 0L) "Closes in $span" else "Closed $span ago"
    }

    fun encodeAttempts(attempts: List<QuizAttemptSummary>): String =
        json.encodeToString(attempts)

    fun decodeAttempts(raw: String?): List<QuizAttemptSummary> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<QuizAttemptSummary>>(raw) }.getOrDefault(emptyList())
    }

    fun encodeStringList(items: List<String>): String =
        json.encodeToString(items)

    fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    fun encodeQuestions(questions: List<ParsedQuizQuestion>): String =
        json.encodeToString(questions)

    fun decodeQuestions(raw: String?): List<ParsedQuizQuestion> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ParsedQuizQuestion>>(raw) }.getOrDefault(emptyList())
    }

    internal fun formatAttemptScore(
        rawSumGrades: Double?,
        maxGrade: Double,
        sumGradesMax: Double,
    ): String {
        if (rawSumGrades == null) return ""
        return if (maxGrade > 0.0 && sumGradesMax > 0.0) {
            val scaled = (rawSumGrades / sumGradesMax) * maxGrade
            "${formatNumber(scaled)} / ${formatNumber(maxGrade)}"
        } else if (sumGradesMax > 0.0) {
            "${formatNumber(rawSumGrades)} / ${formatNumber(sumGradesMax)}"
        } else {
            formatNumber(rawSumGrades)
        }
    }

    private fun formatNumber(value: Double): String {
        val rounded = kotlin.math.round(value * 100.0) / 100.0
        return if (rounded == rounded.toLong().toDouble()) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    private fun findChoiceRowContainer(input: Element, boundary: Element): Element {
        var cur = input.parent()
        while (cur != null && cur != boundary) {
            val classes = cur.classNames()
            if (classes.any { it == "r0" || it == "r1" || it == "d-flex" || it == "form-check" }) {
                return cur
            }
            cur = cur.parent()
        }
        return input.parent() ?: boundary
    }

    private fun extractQuestionTypeFromClasses(classes: Set<String>): String {
        val known = setOf(
            "multichoice", "truefalse", "shortanswer", "numerical", "essay",
            "match", "gapselect", "multianswer", "calculated", "calculatedsimple",
            "calculatedmulti", "ddwtos", "ddimageortext", "ddmarker", "description",
        )
        return classes.firstOrNull { it.lowercase(Locale.ROOT) in known }.orEmpty()
    }

    private fun extractQuestionStateFromClasses(classes: Set<String>): String {
        val known = setOf(
            "correct", "partiallycorrect", "incorrect", "notanswered",
            "complete", "notyetanswered", "answersaved", "needsgrading",
            "gradedright", "gradedpartial", "gradedwrong",
        )
        return classes.firstOrNull { it.lowercase(Locale.ROOT) in known }.orEmpty()
    }

    private fun parseExternalFiles(arr: JsonArray?): List<AnnouncementAttachment> {
        if (arr == null) return emptyList()
        val out = mutableListOf<AnnouncementAttachment>()
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val url = obj.strField("fileurl").orEmpty().trim()
            if (url.isBlank()) continue
            val filename = obj.strField("filename").orEmpty().trim().ifBlank { "attachment" }
            val size = obj.longField("filesize") ?: 0L
            val mime = obj.strField("mimetype").orEmpty().trim()
            out += AnnouncementAttachment(
                filename = filename,
                fileSize = size,
                fileUrl = url,
                mimeType = mime,
            )
        }
        return out
    }

    private fun decodeHtmlEntities(raw: String): String =
        if (raw.contains('&') || raw.contains('<')) Jsoup.parse(raw).text() else raw

    private fun resolveUrl(baseUrl: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        return runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrDefault(trimmed)
    }

    private fun extractQueryLong(url: String, key: String): Long? {
        val regex = Regex("""[?&]$key=(\d+)""")
        return regex.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    private fun JsonObject.strField(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longField(key: String): Long? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.longOrNull ?: p.contentOrNull?.toLongOrNull()
    }

    private fun JsonObject.intField(key: String): Int? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.intOrNull ?: p.contentOrNull?.toIntOrNull()
    }

    private fun JsonObject.doubleField(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.contentOrNull?.toDoubleOrNull()
    }

    private fun JsonObject.boolField(key: String): Boolean? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.booleanOrNull ?: p.intOrNull?.let { it != 0 }
    }
}
