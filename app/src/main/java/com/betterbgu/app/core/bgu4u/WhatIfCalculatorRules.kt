package com.betterbgu.app.core.bgu4u

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.Bgu4uTranscriptSummaryEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.WhatIfCourseOverrideEntity
import com.betterbgu.app.core.database.WhatIfCustomCourseEntity
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

@Serializable
data class WhatIfGradeComponent(
    val id: String,
    val name: String,
    val weightPercent: Double,
    val score: Double? = null,
    val isShield: Boolean = false,
)

enum class WhatIfCourseSource {
    BGU4U,
    CATALOG,
    FREE;

    companion object {
        fun fromStored(raw: String): WhatIfCourseSource = when (raw.uppercase()) {
            "CATALOG" -> CATALOG
            "FREE" -> FREE
            else -> BGU4U
        }
    }
}

data class WhatIfBreakdownResult(
    val computedGrade: Int?,
    val exactGrade: Double?,
    val totalWeight: Double,
    val filledWeight: Double,
    val missingComponentName: String?,
    val missingComponentWeight: Double?,
    val requiredForTarget90: Int?,
    val requiredForPass56: Int?,
    val hasBlankComponent: Boolean,
)

data class WhatIfCourseItem(
    val id: String,
    val source: WhatIfCourseSource,
    val courseCode: String,
    val title: String,
    val year: Int,
    val semester: Int,
    val originalGrade: Int?,
    val originalStatus: Bgu4uGradeStatus?,
    val originalCredits: Double?,
    val directGrade: Int?,
    val credits: Double,
    val isIncluded: Boolean,
    val useBreakdown: Boolean,
    val components: List<WhatIfGradeComponent>,
    val breakdownResult: WhatIfBreakdownResult?,
    val effectiveGrade: Int?,
    val isSupersededRetake: Boolean,
    val isModified: Boolean,
    val matchedMoodleCourseId: Long?,
    val accentColorHex: String?,
) {
    val semesterKey: Bgu4uSemesterKey get() = Bgu4uSemesterKey(year = year, semester = semester)

    val isCreditsModified: Boolean
        get() = source == WhatIfCourseSource.BGU4U &&
            originalCredits != null &&
            abs(credits - originalCredits) > 0.001

    val isGradeModified: Boolean
        get() = source == WhatIfCourseSource.BGU4U &&
            effectiveGrade != originalGrade
}

data class WhatIfSummaryMetrics(
    val baselineGpa: Double?,
    val baselineCredits: Double,
    val officialGpa: Double?,
    val officialCredits: Double?,
    val simulatedGpa: Double?,
    val simulatedCredits: Double,
    val gpaDelta: Double?,
    val creditsDelta: Double,
    val modifiedCount: Int,
    val customCount: Int,
)

data class WhatIfSemesterMetrics(
    val key: Bgu4uSemesterKey,
    val totalCredits: Double,
    val gradedCredits: Double,
    val weightedAverage: Double?,
    val courseCount: Int,
)

data class WhatIfComputation(
    val items: List<WhatIfCourseItem>,
    val semesters: List<Bgu4uSemesterKey>,
    val summary: WhatIfSummaryMetrics,
)

data class WhatIfOverrideReconciliation(
    val overridesToUpsert: List<WhatIfCourseOverrideEntity>,
    val overrideIdsToDelete: List<String>,
)

/**
 * Pure-JVM calculation engine for the What-If Grade Calculator:
 * - Joins official BGU4U courses with local overrides and user-added catalog/free courses
 * - Deduplicates repeated course codes (retakes) so only the latest graded attempt counts
 * - Evaluates weighted percentage breakdowns with optional BGU "מגן" (shield) protection
 * - Solves required score on a single missing component (e.g. final exam) for target grades
 */
object WhatIfCalculatorRules {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    val CREDIT_PRESETS: List<Double> = listOf(2.0, 2.5, 3.0, 3.5, 4.0, 4.5, 5.0)
    val GRADE_PRESETS: List<Int> = listOf(65, 75, 80, 85, 90, 95, 100)

    data class ComponentPreset(
        val name: String,
        val defaultWeight: Double,
        val defaultShield: Boolean = false,
    )

    val COMPONENT_PRESETS: List<ComponentPreset> = listOf(
        ComponentPreset("בחינה סופית", 70.0),
        ComponentPreset("תרגילי בית", 20.0),
        ComponentPreset("בוחן", 10.0, defaultShield = true),
        ComponentPreset("מעבדה", 15.0),
        ComponentPreset("פרויקט", 30.0),
    )

    fun encodeComponents(components: List<WhatIfGradeComponent>): String {
        if (components.isEmpty()) return "[]"
        return json.encodeToString(components)
    }

    fun decodeComponents(raw: String?): List<WhatIfGradeComponent> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return runCatching {
            json.decodeFromString<List<WhatIfGradeComponent>>(raw)
        }.getOrDefault(emptyList())
    }

    fun defaultBreakdownComponents(seedScore: Int?): List<WhatIfGradeComponent> {
        val examScore = seedScore?.toDouble()
        return listOf(
            WhatIfGradeComponent(
                id = "exam_1",
                name = "בחינה סופית",
                weightPercent = 70.0,
                score = examScore,
                isShield = false,
            ),
            WhatIfGradeComponent(
                id = "hw_1",
                name = "תרגילי בית",
                weightPercent = 30.0,
                score = null,
                isShield = false,
            ),
        )
    }

    /**
     * Computes weighted course grade from percentage components, supporting:
     * - Optional BGU "מגן" (shield): if a shield component's score is below the primary exam
     *   component's score, its weight shifts to the exam so it can only improve the grade.
     * - Missing-component solver: when weights sum to 100% and exactly one component has a blank
     *   score, computes the required score to reach 90 (and pass 56) instead of distorting GPA.
     */
    fun computeBreakdown(components: List<WhatIfGradeComponent>): WhatIfBreakdownResult {
        val active = components.filter { it.weightPercent > 0.0 }
        if (active.isEmpty()) {
            return WhatIfBreakdownResult(
                computedGrade = null,
                exactGrade = null,
                totalWeight = 0.0,
                filledWeight = 0.0,
                missingComponentName = null,
                missingComponentWeight = null,
                requiredForTarget90 = null,
                requiredForPass56 = null,
                hasBlankComponent = false,
            )
        }

        val totalWeight = active.sumOf { it.weightPercent }
        val blankComps = active.filter { it.score == null }
        val filledComps = active.filter { it.score != null }
        val filledWeight = filledComps.sumOf { it.weightPercent }

        // If any positive-weight component is left blank, don't emit a misleading partial final grade
        if (blankComps.isNotEmpty()) {
            val singleMissing = blankComps.singleOrNull()
            val canSolve = singleMissing != null && abs(totalWeight - 100.0) < 0.01 && singleMissing.weightPercent > 0.0
            val required90 = if (canSolve) {
                computeRequiredScoreForMissing(
                    filledComps = filledComps,
                    missingComp = singleMissing!!,
                    targetGrade = 90.0,
                )
            } else {
                null
            }
            val required56 = if (canSolve) {
                computeRequiredScoreForMissing(
                    filledComps = filledComps,
                    missingComp = singleMissing!!,
                    targetGrade = 56.0,
                )
            } else {
                null
            }
            return WhatIfBreakdownResult(
                computedGrade = null,
                exactGrade = null,
                totalWeight = totalWeight,
                filledWeight = filledWeight,
                missingComponentName = singleMissing?.name,
                missingComponentWeight = singleMissing?.weightPercent,
                requiredForTarget90 = required90,
                requiredForPass56 = required56,
                hasBlankComponent = true,
            )
        }

        val anchorScore = findExamAnchorScore(filledComps)
        var weightedSum = 0.0
        for (comp in filledComps) {
            val rawScore = (comp.score ?: 0.0).coerceIn(0.0, 100.0)
            val appliedScore = if (comp.isShield && anchorScore != null && rawScore < anchorScore) {
                anchorScore
            } else {
                rawScore
            }
            weightedSum += appliedScore * comp.weightPercent
        }

        val exact = if (filledWeight > 0.0) weightedSum / filledWeight else null
        val rounded = exact?.roundToInt()?.coerceIn(0, 100)
        return WhatIfBreakdownResult(
            computedGrade = rounded,
            exactGrade = exact,
            totalWeight = totalWeight,
            filledWeight = filledWeight,
            missingComponentName = null,
            missingComponentWeight = null,
            requiredForTarget90 = null,
            requiredForPass56 = null,
            hasBlankComponent = false,
        )
    }

    private fun findExamAnchorScore(filledComps: List<WhatIfGradeComponent>): Double? {
        val nonShield = filledComps.filter { !it.isShield && it.score != null }
        val explicitExam = nonShield.firstOrNull { comp ->
            val n = comp.name.trim()
            n.contains("בחינ") || n.contains("מבחן") || n.contains("exam", ignoreCase = true)
        }
        return (explicitExam ?: nonShield.maxByOrNull { it.weightPercent })?.score?.coerceIn(0.0, 100.0)
    }

    private fun computeRequiredScoreForMissing(
        filledComps: List<WhatIfGradeComponent>,
        missingComp: WhatIfGradeComponent,
        targetGrade: Double,
    ): Int {
        // Without shield transfer: standard linear solve
        val knownWeighted = filledComps.sumOf { (it.score ?: 0.0).coerceIn(0.0, 100.0) * it.weightPercent }
        val standardNeeded = (targetGrade * 100.0 - knownWeighted) / missingComp.weightPercent

        // If the missing component is the exam itself (not shield), shield components with score < needed
        // would shift their weight onto the exam, reducing or keeping the required exam grade <= targetGrade.
        if (!missingComp.isShield && filledComps.any { it.isShield }) {
            // Check exact integer solution in 0..100 for guaranteed accuracy under shield rules
            for (candidate in 0..100) {
                val testComps = filledComps + missingComp.copy(score = candidate.toDouble())
                val exact = computeBreakdown(testComps).exactGrade ?: continue
                if (exact >= targetGrade - 0.5) {
                    return candidate
                }
            }
            return ceil(standardNeeded).toInt().coerceAtLeast(0)
        }

        return ceil(standardNeeded).toInt().coerceAtLeast(0)
    }

    /**
     * Checks whether a BGU4U override row matches the original BGU4U course exactly and can be deleted.
     */
    fun isOverrideNoOp(
        override: WhatIfCourseOverrideEntity,
        original: Bgu4uCourseRecordEntity,
    ): Boolean {
        val origStatus = parseGradeStatus(original.gradeStatus)
        val origNumeric = if (origStatus == Bgu4uGradeStatus.GRADED || origStatus == Bgu4uGradeStatus.FAILED) {
            original.numericGrade
        } else {
            null
        }
        val gradeSame = override.overrideGrade == null || override.overrideGrade == origNumeric
        val creditsSame = override.overrideCredits == null || abs(override.overrideCredits - original.credits) <= 0.001
        val componentsEmpty = decodeComponents(override.componentsJson).isEmpty()
        return override.isIncluded && !override.useBreakdown && gradeSame && creditsSame && componentsEmpty
    }

    /**
     * When a previously ungraded (`PENDING`) BGU4U course receives its official published grade
     * during a BGU4U sync, automatically clears pre-grade guesses (`overrideGrade` / `useBreakdown`)
     * so the newly published official grade takes effect immediately, while preserving overrides on
     * courses that were already graded when the student simulated a change (e.g., retake simulations)
     * as well as any custom credit/exclusion edits.
     */
    fun reconcileOverridesForPublishedGrades(
        previousCourses: List<Bgu4uCourseRecordEntity>,
        incomingCourses: List<Bgu4uCourseRecordEntity>,
        existingOverrides: List<WhatIfCourseOverrideEntity>,
        nowMs: Long,
    ): WhatIfOverrideReconciliation {
        if (previousCourses.isEmpty() || incomingCourses.isEmpty() || existingOverrides.isEmpty()) {
            return WhatIfOverrideReconciliation(emptyList(), emptyList())
        }
        val prevById = previousCourses.associateBy { it.id }
        val incomingById = incomingCourses.associateBy { it.id }
        val toUpsert = ArrayList<WhatIfCourseOverrideEntity>()
        val toDelete = ArrayList<String>()

        for (ov in existingOverrides) {
            val prev = prevById[ov.bgu4uRecordId] ?: continue
            val next = incomingById[ov.bgu4uRecordId] ?: continue
            val prevStatus = parseGradeStatus(prev.gradeStatus)
            val nextStatus = parseGradeStatus(next.gradeStatus)
            val wasUngraded = prevStatus == Bgu4uGradeStatus.PENDING || prev.numericGrade == null
            val isNowOfficiallyGraded = nextStatus == Bgu4uGradeStatus.GRADED && next.numericGrade != null
            if (!wasUngraded || !isNowOfficiallyGraded) continue

            val cleaned = ov.copy(
                overrideGrade = null,
                useBreakdown = false,
                componentsJson = "[]",
                updatedAt = nowMs,
            )
            if (isOverrideNoOp(cleaned, next)) {
                toDelete.add(ov.bgu4uRecordId)
            } else {
                toUpsert.add(cleaned)
            }
        }
        return WhatIfOverrideReconciliation(
            overridesToUpsert = toUpsert,
            overrideIdsToDelete = toDelete,
        )
    }

    /**
     * Builds the full What-If course list, semester keys, and baseline vs. simulated GPA metrics.
     */
    fun compute(
        summary: Bgu4uTranscriptSummaryEntity?,
        bgu4uRecords: List<Bgu4uCourseRecordEntity>,
        overrides: List<WhatIfCourseOverrideEntity>,
        customCourses: List<WhatIfCustomCourseEntity>,
        moodleCourses: List<CourseEntity>,
        gezerExams: List<ExamRecordEntity>,
    ): WhatIfComputation {
        val overrideById = overrides.associateBy { it.bgu4uRecordId }

        val rawBguItems = bgu4uRecords.map { record ->
            val matchedMoodle = Bgu4uRules.matchMoodleCourse(record.courseNumber8, moodleCourses)
            val matchedGezer = Bgu4uRules.matchGezerExamsForCourse(record, gezerExams)
            val title = Bgu4uRules.resolveDisplayTitle(record, matchedMoodle, matchedGezer)
            val status = parseGradeStatus(record.gradeStatus)
            val origGrade = when (status) {
                Bgu4uGradeStatus.GRADED,
                Bgu4uGradeStatus.FAILED,
                -> record.numericGrade
                else -> null
            }
            val ov = overrideById[record.id]
            val directGrade = if (ov != null && ov.overrideGrade != null) ov.overrideGrade else origGrade
            val credits = ov?.overrideCredits ?: record.credits
            val isIncluded = ov?.isIncluded ?: true
            val useBreakdown = ov?.useBreakdown ?: false
            val components = decodeComponents(ov?.componentsJson)
            val breakdown = if (useBreakdown && components.isNotEmpty()) computeBreakdown(components) else null
            val effectiveGrade = if (useBreakdown && components.isNotEmpty()) {
                breakdown?.computedGrade
            } else {
                directGrade
            }

            val modified = ov != null && (
                !isIncluded ||
                    useBreakdown ||
                    effectiveGrade != origGrade ||
                    abs(credits - record.credits) > 0.001
                )

            WhatIfCourseItem(
                id = record.id,
                source = WhatIfCourseSource.BGU4U,
                courseCode = record.courseCode,
                title = title,
                year = record.year,
                semester = record.semester,
                originalGrade = origGrade,
                originalStatus = status,
                originalCredits = record.credits,
                directGrade = directGrade,
                credits = credits,
                isIncluded = isIncluded,
                useBreakdown = useBreakdown,
                components = components,
                breakdownResult = breakdown,
                effectiveGrade = effectiveGrade,
                isSupersededRetake = false,
                isModified = modified,
                matchedMoodleCourseId = matchedMoodle?.id,
                accentColorHex = matchedMoodle?.accentColorHex,
            )
        }

        val rawCustomItems = customCourses.map { custom ->
            val components = decodeComponents(custom.componentsJson)
            val breakdown = if (custom.useBreakdown && components.isNotEmpty()) computeBreakdown(components) else null
            val effectiveGrade = if (custom.useBreakdown && components.isNotEmpty()) {
                breakdown?.computedGrade
            } else {
                custom.directGrade
            }
            val code8 = if (custom.courseCode.isNotBlank()) Bgu4uRules.toCourseNumber8(custom.courseCode) else ""
            val matchedMoodle = if (code8.length == 8) Bgu4uRules.matchMoodleCourse(code8, moodleCourses) else null

            WhatIfCourseItem(
                id = custom.id,
                source = WhatIfCourseSource.fromStored(custom.source),
                courseCode = custom.courseCode,
                title = custom.title,
                year = custom.year,
                semester = custom.semester,
                originalGrade = null,
                originalStatus = null,
                originalCredits = null,
                directGrade = custom.directGrade,
                credits = custom.credits,
                isIncluded = custom.isIncluded,
                useBreakdown = custom.useBreakdown,
                components = components,
                breakdownResult = breakdown,
                effectiveGrade = effectiveGrade,
                isSupersededRetake = false,
                isModified = true,
                matchedMoodleCourseId = matchedMoodle?.id,
                accentColorHex = matchedMoodle?.accentColorHex,
            )
        }

        val allSorted = (rawCustomItems + rawBguItems).sortedWith(
            compareByDescending<WhatIfCourseItem> { it.year }
                .thenByDescending { it.semester }
                .thenBy { if (it.source == WhatIfCourseSource.BGU4U) 1 else 0 }
                .thenBy { it.courseCode }
                .thenBy { it.title },
        )

        // Identify superseded retakes (same non-blank courseCode where a newer attempt has an active grade)
        val latestGradedSimIdByCode = HashMap<String, String>()
        for (item in allSorted) {
            val normalizedCode = item.courseCode.trim()
            if (normalizedCode.isEmpty()) continue
            if (item.isIncluded && item.effectiveGrade != null && item.credits > 0.0) {
                latestGradedSimIdByCode.putIfAbsent(normalizedCode, item.id)
            }
        }

        val finalItems = allSorted.map { item ->
            val normalizedCode = item.courseCode.trim()
            val winnerId = if (normalizedCode.isNotEmpty()) latestGradedSimIdByCode[normalizedCode] else null
            val superseded = winnerId != null && winnerId != item.id && item.effectiveGrade != null
            if (superseded) item.copy(isSupersededRetake = true) else item
        }

        // Baseline GPA (from original BGU4U graded courses, deduplicating retakes by latest term)
        val latestBaselineIdByCode = HashMap<String, String>()
        val sortedBguDesc = rawBguItems.sortedWith(
            compareByDescending<WhatIfCourseItem> { it.year }
                .thenByDescending { it.semester },
        )
        for (item in sortedBguDesc) {
            val code = item.courseCode.trim()
            if (item.originalStatus == Bgu4uGradeStatus.GRADED &&
                item.originalGrade != null &&
                (item.originalCredits ?: 0.0) > 0.0
            ) {
                if (code.isNotEmpty()) {
                    latestBaselineIdByCode.putIfAbsent(code, item.id)
                }
            }
        }

        var baselineWeighted = 0.0
        var baselineCredits = 0.0
        for (item in sortedBguDesc) {
            val code = item.courseCode.trim()
            val isWinner = code.isEmpty() || latestBaselineIdByCode[code] == item.id
            val origCredits = item.originalCredits ?: 0.0
            if (isWinner &&
                item.originalStatus == Bgu4uGradeStatus.GRADED &&
                item.originalGrade != null &&
                origCredits > 0.0
            ) {
                baselineWeighted += item.originalGrade * origCredits
                baselineCredits += origCredits
            }
        }
        val baselineGpa = if (baselineCredits > 0.0) baselineWeighted / baselineCredits else null

        // Simulated GPA
        var simWeighted = 0.0
        var simCredits = 0.0
        for (item in finalItems) {
            if (item.isIncluded && !item.isSupersededRetake && item.effectiveGrade != null && item.credits > 0.0) {
                simWeighted += item.effectiveGrade * item.credits
                simCredits += item.credits
            }
        }
        val simulatedGpa = if (simCredits > 0.0) simWeighted / simCredits else null

        val referenceGpa = baselineGpa ?: summary?.officialGpa
        val gpaDelta = if (simulatedGpa != null && referenceGpa != null) {
            simulatedGpa - referenceGpa
        } else {
            null
        }
        val creditsDelta = simCredits - baselineCredits

        val modifiedCount = finalItems.count { it.isModified }
        val customCount = rawCustomItems.size

        val semesters = finalItems
            .map { it.semesterKey }
            .distinct()
            .sortedWith(
                compareByDescending<Bgu4uSemesterKey> { it.year }
                    .thenByDescending { it.semester },
            )

        return WhatIfComputation(
            items = finalItems,
            semesters = semesters,
            summary = WhatIfSummaryMetrics(
                baselineGpa = baselineGpa,
                baselineCredits = baselineCredits,
                officialGpa = summary?.officialGpa,
                officialCredits = summary?.officialCredits,
                simulatedGpa = simulatedGpa,
                simulatedCredits = simCredits,
                gpaDelta = gpaDelta,
                creditsDelta = creditsDelta,
                modifiedCount = modifiedCount,
                customCount = customCount,
            ),
        )
    }

    fun computeSemesterMetrics(
        key: Bgu4uSemesterKey,
        items: List<WhatIfCourseItem>,
    ): WhatIfSemesterMetrics {
        val matching = items.filter { it.semesterKey == key }
        var totalCredits = 0.0
        var gradedCredits = 0.0
        var weightedSum = 0.0
        for (item in matching) {
            if (item.isIncluded) {
                totalCredits += item.credits
                if (!item.isSupersededRetake && item.effectiveGrade != null && item.credits > 0.0) {
                    weightedSum += item.effectiveGrade * item.credits
                    gradedCredits += item.credits
                }
            }
        }
        return WhatIfSemesterMetrics(
            key = key,
            totalCredits = totalCredits,
            gradedCredits = gradedCredits,
            weightedAverage = if (gradedCredits > 0.0) weightedSum / gradedCredits else null,
            courseCount = matching.size,
        )
    }

    /**
     * Generates quick-pick academic terms for adding a new course, anchored around the latest
     * known transcript term or the current BGU academic calendar term.
     */
    fun buildSuggestedSemesters(
        existingSemesters: List<Bgu4uSemesterKey>,
        calendarYear: Int,
        calendarMonth1To12: Int,
    ): List<Bgu4uSemesterKey> {
        // BGU academic year: Oct-Dec of calendar Y belongs to academic year Y+1 (Fall = 1).
        val currentAcademicTerm = when (calendarMonth1To12) {
            in 10..12 -> Bgu4uSemesterKey(year = calendarYear + 1, semester = 1)
            in 1..2 -> Bgu4uSemesterKey(year = calendarYear, semester = 1)
            in 3..7 -> Bgu4uSemesterKey(year = calendarYear, semester = 2)
            else -> Bgu4uSemesterKey(year = calendarYear, semester = 3)
        }

        val latestExisting = existingSemesters
            .filter { it.year > 0 && it.semester in 1..3 }
            .maxWithOrNull(compareBy<Bgu4uSemesterKey> { it.year }.thenBy { it.semester })

        val anchor = if (latestExisting != null &&
            (latestExisting.year > currentAcademicTerm.year ||
                (latestExisting.year == currentAcademicTerm.year && latestExisting.semester >= currentAcademicTerm.semester))
        ) {
            latestExisting
        } else {
            currentAcademicTerm
        }

        val result = LinkedHashSet<Bgu4uSemesterKey>()
        result.add(anchor)
        var cursor = anchor
        repeat(4) {
            cursor = nextAcademicTerm(cursor)
            result.add(cursor)
        }
        return result.toList()
    }

    fun nextAcademicTerm(term: Bgu4uSemesterKey): Bgu4uSemesterKey = when (term.semester) {
        1 -> Bgu4uSemesterKey(term.year, 2)
        2 -> Bgu4uSemesterKey(term.year, 3)
        else -> Bgu4uSemesterKey(term.year + 1, 1)
    }

    fun formatTermWithGregorian(term: Bgu4uSemesterKey): String {
        val heb = Bgu4uRules.formatSemesterLabelHe(term.year, term.semester)
        return if (term.year > 0) "$heb (${term.year})" else heb
    }

    private fun parseGradeStatus(raw: String): Bgu4uGradeStatus {
        return runCatching { Bgu4uGradeStatus.valueOf(raw) }
            .getOrDefault(Bgu4uGradeStatus.PENDING)
    }
}
