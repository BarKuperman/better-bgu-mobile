package com.betterbgu.app.core.bgu4u

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.Bgu4uTranscriptSummaryEntity
import com.betterbgu.app.core.database.WhatIfCourseOverrideEntity
import com.betterbgu.app.core.database.WhatIfCustomCourseEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatIfCalculatorRulesTest {

    private fun bguRecord(
        id: String,
        courseCode: String,
        year: Int,
        semester: Int,
        grade: Int?,
        status: String = if (grade != null) "GRADED" else "PENDING",
        credits: Double = 4.0,
        titleHe: String = "קורס $courseCode",
    ) = Bgu4uCourseRecordEntity(
        id = id,
        degreeCode = "1",
        year = year,
        semester = semester,
        rowOrder = 0,
        courseCode = courseCode,
        courseNumber8 = Bgu4uRules.toCourseNumber8(courseCode),
        groupNumber = "1",
        titleHe = titleHe,
        titleEn = "Course $courseCode",
        lecturerHe = null,
        lecturerEn = "",
        courseType = "Lecture",
        gradeRaw = grade?.toString() ?: "====",
        numericGrade = grade,
        gradeStatus = status,
        credits = credits,
        hours = credits,
        moedGradesJson = "[]",
        lastSyncedAt = 1_000L,
    )

    @Test
    fun compute_baselineAndOverrides_updatesWeightedGpaAndCreditsDelta() {
        val records = listOf(
            bguRecord("r1", "202.1.1031", 2026, 1, grade = 80, credits = 4.0),
            bguRecord("r2", "201.1.0021", 2026, 1, grade = 90, credits = 6.0),
            bguRecord("r3", "202.1.2031", 2026, 2, grade = null, status = "PENDING", credits = 4.5),
            bguRecord("r4", "100.1.0001", 2025, 1, grade = null, status = "PASS", credits = 2.0),
        )
        val summary = Bgu4uTranscriptSummaryEntity(
            degreeCode = "1",
            degreeTitleHe = "מדעי המחשב",
            degreeTitleEn = "CS",
            departmentName = "202",
            officialGpa = 86.0,
            officialCredits = 10.0,
            lastSyncedAt = 1_000L,
        )

        // Baseline: (80*4 + 90*6) / 10 = 86.0
        val base = WhatIfCalculatorRules.compute(
            summary = summary,
            bgu4uRecords = records,
            overrides = emptyList(),
            customCourses = emptyList(),
            moodleCourses = emptyList(),
            gezerExams = emptyList(),
        )
        assertEquals(86.0, base.summary.baselineGpa!!, 0.001)
        assertEquals(86.0, base.summary.simulatedGpa!!, 0.001)
        assertEquals(10.0, base.summary.simulatedCredits, 0.001)
        assertEquals(0, base.summary.modifiedCount)

        // Override r1 grade 80 -> 90 and credits 4.0 -> 5.0; give pending r3 grade 96
        val overrides = listOf(
            WhatIfCourseOverrideEntity(
                bgu4uRecordId = "r1",
                overrideGrade = 90,
                overrideCredits = 5.0,
                isIncluded = true,
                useBreakdown = false,
                componentsJson = "[]",
                updatedAt = 2_000L,
            ),
            WhatIfCourseOverrideEntity(
                bgu4uRecordId = "r3",
                overrideGrade = 96,
                overrideCredits = 4.5,
                isIncluded = true,
                useBreakdown = false,
                componentsJson = "[]",
                updatedAt = 2_000L,
            ),
        )
        val simulated = WhatIfCalculatorRules.compute(
            summary = summary,
            bgu4uRecords = records,
            overrides = overrides,
            customCourses = emptyList(),
            moodleCourses = emptyList(),
            gezerExams = emptyList(),
        )
        // Simulated: (90*5 + 90*6 + 96*4.5) / (5 + 6 + 4.5) = 1422 / 15.5 = 91.7419
        assertEquals(91.7419, simulated.summary.simulatedGpa!!, 0.001)
        assertEquals(15.5, simulated.summary.simulatedCredits, 0.001)
        assertEquals(5.5, simulated.summary.creditsDelta, 0.001)
        assertEquals(2, simulated.summary.modifiedCount)
    }

    @Test
    fun compute_catalogRetake_supersedesOlderBgu4uAttempt() {
        val records = listOf(
            bguRecord("r1", "202.1.1031", 2025, 2, grade = 70, credits = 4.0),
            bguRecord("r2", "201.1.0021", 2025, 2, grade = 90, credits = 4.0),
        )
        val retakeCustom = WhatIfCustomCourseEntity(
            id = "custom_1",
            source = "CATALOG",
            courseCode = "202.1.1031",
            title = "מבני נתונים",
            year = 2026,
            semester = 2,
            credits = 4.0,
            directGrade = 94,
            isIncluded = true,
            useBreakdown = false,
            componentsJson = "[]",
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )

        val result = WhatIfCalculatorRules.compute(
            summary = null,
            bgu4uRecords = records,
            overrides = emptyList(),
            customCourses = listOf(retakeCustom),
            moodleCourses = emptyList(),
            gezerExams = emptyList(),
        )

        // Baseline: (70*4 + 90*4)/8 = 80.0
        assertEquals(80.0, result.summary.baselineGpa!!, 0.001)
        // Simulated: retake (94*4) replaces old 70*4 -> (94*4 + 90*4)/8 = 92.0
        assertEquals(92.0, result.summary.simulatedGpa!!, 0.001)
        assertEquals(8.0, result.summary.simulatedCredits, 0.001)
        assertTrue(result.items.first { it.id == "r1" }.isSupersededRetake)
        assertFalse(result.items.first { it.id == "custom_1" }.isSupersededRetake)
    }

    @Test
    fun computeBreakdown_standardWeightsAndShieldProtection() {
        // Shield quiz LOWER than exam -> weight transfers to exam (exam=88 covers 80%, hw=98 covers 20%)
        val shieldLower = listOf(
            WhatIfGradeComponent("1", "בחינה סופית", 70.0, 88.0, isShield = false),
            WhatIfGradeComponent("2", "תרגילי בית", 20.0, 98.0, isShield = false),
            WhatIfGradeComponent("3", "בוחן אמצע", 10.0, 60.0, isShield = true),
        )
        val lowerRes = WhatIfCalculatorRules.computeBreakdown(shieldLower)
        // (88*70 + 98*20 + 88*10) / 100 = 90.0
        assertEquals(90.0, lowerRes.exactGrade!!, 0.001)
        assertEquals(90, lowerRes.computedGrade)

        // Shield quiz HIGHER than exam -> counts at its full score (98)
        val shieldHigher = listOf(
            WhatIfGradeComponent("1", "בחינה סופית", 70.0, 80.0, isShield = false),
            WhatIfGradeComponent("2", "תרגילי בית", 20.0, 90.0, isShield = false),
            WhatIfGradeComponent("3", "בוחן אמצע", 10.0, 100.0, isShield = true),
        )
        val higherRes = WhatIfCalculatorRules.computeBreakdown(shieldHigher)
        // (80*70 + 90*20 + 100*10) / 100 = 84.0
        assertEquals(84.0, higherRes.exactGrade!!, 0.001)
        assertEquals(84, higherRes.computedGrade)
    }

    @Test
    fun computeBreakdown_singleBlankComponent_solvesRequiredScoreWithoutSkewingGpa() {
        val comps = listOf(
            WhatIfGradeComponent("1", "בחינה סופית", 70.0, null, isShield = false),
            WhatIfGradeComponent("2", "תרגילי בית", 30.0, 100.0, isShield = false),
        )
        val res = WhatIfCalculatorRules.computeBreakdown(comps)
        assertNull(res.computedGrade)
        assertTrue(res.hasBlankComponent)
        assertEquals("בחינה סופית", res.missingComponentName)
        // Need 90 total: (90*100 - 30*100)/70 = 6000/70 = 85.71 -> ceil = 86
        assertEquals(86, res.requiredForTarget90)
        // Need 56 total: (56*100 - 30*100)/70 = 2600/70 = 37.14 -> ceil = 38
        assertEquals(38, res.requiredForPass56)
    }

    @Test
    fun isOverrideNoOp_detectsRevertToOriginal() {
        val orig = bguRecord("r1", "202.1.1031", 2026, 1, grade = 85, credits = 4.0)
        val same = WhatIfCourseOverrideEntity(
            bgu4uRecordId = "r1",
            overrideGrade = 85,
            overrideCredits = 4.0,
            isIncluded = true,
            useBreakdown = false,
            componentsJson = "[]",
            updatedAt = 100L,
        )
        assertTrue(WhatIfCalculatorRules.isOverrideNoOp(same, orig))
        assertFalse(WhatIfCalculatorRules.isOverrideNoOp(same.copy(overrideCredits = 4.5), orig))
        assertFalse(WhatIfCalculatorRules.isOverrideNoOp(same.copy(isIncluded = false), orig))
    }

    @Test
    fun buildSuggestedSemesters_anchorsOnLatestTermAndAdvancesChronologically() {
        val suggested = WhatIfCalculatorRules.buildSuggestedSemesters(
            existingSemesters = listOf(Bgu4uSemesterKey(2026, 2), Bgu4uSemesterKey(2026, 1)),
            calendarYear = 2026,
            calendarMonth1To12 = 5,
        )
        assertEquals(5, suggested.size)
        assertEquals(Bgu4uSemesterKey(2026, 2), suggested[0])
        assertEquals(Bgu4uSemesterKey(2026, 3), suggested[1])
        assertEquals(Bgu4uSemesterKey(2027, 1), suggested[2])
        assertEquals(Bgu4uSemesterKey(2027, 2), suggested[3])
        assertEquals(Bgu4uSemesterKey(2027, 3), suggested[4])
        assertNotNull(Bgu4uRules.formatHebrewAcademicYear(suggested[2].year))
    }

    @Test
    fun reconcileOverridesForPublishedGrades_clearsPendingGuessAndPreservesRetakeAndCredits() {
        val prevCourses = listOf(
            bguRecord("pending_only_grade", "202.1.2031", 2026, 2, grade = null, status = "PENDING", credits = 4.5),
            bguRecord("pending_with_credits", "202.1.2041", 2026, 2, grade = null, status = "PENDING", credits = 4.0),
            bguRecord("already_graded", "202.1.1031", 2026, 1, grade = 82, status = "GRADED", credits = 4.0),
        )
        val incomingCourses = listOf(
            bguRecord("pending_only_grade", "202.1.2031", 2026, 2, grade = 89, status = "GRADED", credits = 4.5),
            bguRecord("pending_with_credits", "202.1.2041", 2026, 2, grade = 91, status = "GRADED", credits = 4.0),
            bguRecord("already_graded", "202.1.1031", 2026, 1, grade = 82, status = "GRADED", credits = 4.0),
        )
        val existingOverrides = listOf(
            WhatIfCourseOverrideEntity(
                bgu4uRecordId = "pending_only_grade",
                overrideGrade = 95,
                overrideCredits = 4.5,
                isIncluded = true,
                useBreakdown = true,
                componentsJson = """[{"id":"1","name":"מבחן","weightPercent":100,"score":95,"isShield":false}]""",
                updatedAt = 1_000L,
            ),
            WhatIfCourseOverrideEntity(
                bgu4uRecordId = "pending_with_credits",
                overrideGrade = 85,
                overrideCredits = 5.0, // user also edited credits
                isIncluded = true,
                useBreakdown = false,
                componentsJson = "[]",
                updatedAt = 1_000L,
            ),
            WhatIfCourseOverrideEntity(
                bgu4uRecordId = "already_graded",
                overrideGrade = 94, // intentional retake simulation on already-graded course
                overrideCredits = 4.0,
                isIncluded = true,
                useBreakdown = false,
                componentsJson = "[]",
                updatedAt = 1_000L,
            ),
        )

        val result = WhatIfCalculatorRules.reconcileOverridesForPublishedGrades(
            previousCourses = prevCourses,
            incomingCourses = incomingCourses,
            existingOverrides = existingOverrides,
            nowMs = 5_000L,
        )

        // pending_only_grade becomes a no-op -> deleted so newly published 89 takes effect cleanly
        assertEquals(listOf("pending_only_grade"), result.overrideIdsToDelete)
        // pending_with_credits keeps custom 5.0 credits while clearing old pre-grade guess 85
        assertEquals(1, result.overridesToUpsert.size)
        val preserved = result.overridesToUpsert.first()
        assertEquals("pending_with_credits", preserved.bgu4uRecordId)
        assertNull(preserved.overrideGrade)
        assertFalse(preserved.useBreakdown)
        assertEquals(5.0, preserved.overrideCredits!!, 0.001)
    }
}
