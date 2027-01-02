package com.betterbgu.app.core.bgu4u

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.core.network.bgu4u.Bgu4uMoedGrade
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.core.network.bgu4u.ParsedPage22ExamRow
import com.betterbgu.app.core.settings.AcademicYearFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Bgu4uRulesTest {

    @Test
    fun toCourseNumber8_convertsThreePartCode() {
        assertEquals("10112031", Bgu4uRules.toCourseNumber8("101.1.2031"))
        assertEquals("20211011", Bgu4uRules.toCourseNumber8("202.1.1011"))
    }

    @Test
    fun formatSemesterLabelHe_formatsHebrewYearsAndExemptions() {
        assertEquals("פטורים", Bgu4uRules.formatSemesterLabelHe(0, 0))
        assertEquals("תשפ\"ו · א'", Bgu4uRules.formatSemesterLabelHe(2026, 1))
        assertEquals("תשפ\"ו · ב'", Bgu4uRules.formatSemesterLabelHe(2026, 2))
        assertEquals("תשפ\"ז · קיץ", Bgu4uRules.formatSemesterLabelHe(2027, 3))
        assertEquals("2025 · א'", Bgu4uRules.formatSemesterLabelHe(2025, 1, AcademicYearFormat.GREGORIAN))
        assertEquals("2026 · ב'", Bgu4uRules.formatSemesterLabelHe(2026, 2, AcademicYearFormat.GREGORIAN))
        assertEquals("פטורים", Bgu4uRules.formatSemesterLabelHe(0, 0, AcademicYearFormat.GREGORIAN))
        assertEquals("2022–2026", Bgu4uRules.formatAcademicYearRange(2022, 2026, AcademicYearFormat.GREGORIAN))
        assertEquals("תשפ\"ב–תשפ\"ו", Bgu4uRules.formatAcademicYearRange(2022, 2026, AcademicYearFormat.HEBREW))
    }

    @Test
    fun resolveCreditsForGezerCourse_prefersExactSemesterAndFallsBackToLatestCourseRecord() {
        val older = sampleRecord("202.1.2011", 80, 4.0, Bgu4uGradeStatus.GRADED).copy(year = 2025, semester = 1)
        val exact = sampleRecord("202.1.2011", 92, 4.5, Bgu4uGradeStatus.GRADED).copy(year = 2026, semester = 2)
        val zeroCredit = sampleRecord("202.1.0001", null, 0.0, Bgu4uGradeStatus.PASS).copy(year = 2026, semester = 2)
        val records = listOf(older, exact, zeroCredit)

        // Exact semester match wins
        assertEquals(
            4.5,
            Bgu4uRules.resolveCreditsForGezerCourse("20212011", "שנה\"ל תשפ''ו סמסטר ב'", records)!!,
            0.001,
        )
        // Missing semester falls back to most recent record with positive credits
        assertEquals(
            4.5,
            Bgu4uRules.resolveCreditsForGezerCourse("20212011", "שנה\"ל תשפ''ז סמסטר א'", records)!!,
            0.001,
        )
        // Exact 0-credit match is returned as 0.0 (not null)
        assertEquals(
            0.0,
            Bgu4uRules.resolveCreditsForGezerCourse("20210001", "שנה\"ל תשפ''ו סמסטר ב'", records)!!,
            0.001,
        )
        // Unknown course returns null
        assertNull(
            Bgu4uRules.resolveCreditsForGezerCourse("99999999", "שנה\"ל תשפ''ו סמסטר ב'", records),
        )
    }

    @Test
    fun computeSemesterSummary_calculatesCreditWeightedAverage() {
        val courses = listOf(
            sampleRecord("101.1.2031", 90, 5.0, Bgu4uGradeStatus.GRADED),
            sampleRecord("101.1.2041", 80, 2.5, Bgu4uGradeStatus.GRADED),
            sampleRecord("101.1.0001", null, 0.0, Bgu4uGradeStatus.PASS),
        )
        val summary = Bgu4uRules.computeSemesterSummary(Bgu4uSemesterKey(2026, 1), courses)
        // (90*5 + 80*2.5) / 7.5 = 650 / 7.5 = 86.666...
        assertEquals(7.5, summary.totalCredits, 0.001)
        assertEquals(86.666, summary.weightedAverage!!, 0.01)
        assertEquals(2, summary.gradedCourseCount)
    }

    @Test
    fun distributionMath_computesPassRateBucketAndPosition() {
        val buckets = listOf(
            GradeDistributionBucket("0-55", 10),
            GradeDistributionBucket("56-59", 5),
            GradeDistributionBucket("60-64", 10),
            GradeDistributionBucket("65-69", 10),
            GradeDistributionBucket("70-74", 15),
            GradeDistributionBucket("75-79", 15),
            GradeDistributionBucket("80-84", 15),
            GradeDistributionBucket("85-89", 10),
            GradeDistributionBucket("90-94", 5),
            GradeDistributionBucket("94<", 5),
        )
        assertEquals(90.0, Bgu4uRules.computePassRatePercent(buckets, 100)!!, 0.01)
        val pos = Bgu4uRules.computeStudentPosition(score = 88.0, buckets = buckets, totalExaminees = 100, mean = 75.0)
        assertNotNull(pos)
        pos!!
        assertEquals(7, pos.bucketIndex) // 85-89
        assertEquals(13.0, pos.deltaFromMean!!, 0.01)
        assertEquals(85, pos.estimatedPercentile) // 80 below + 5 half = 85%
    }

    @Test
    fun parseGezerSemesterTitle_andMatchGezerExams_scopesBySemesterAndSitting() {
        assertEquals(2026 to 2, Bgu4uRules.parseGezerSemesterTitle("שנה\"ל תשפ''ו סמסטר ב'"))
        assertEquals(2026 to 1, Bgu4uRules.parseGezerSemesterTitle("שנה\"ל תשפ\"ו סמסטר א'"))
        assertEquals(2025 to 3, Bgu4uRules.parseGezerSemesterTitle("שנה\"ל תשפ''ה סמסטר קיץ"))

        val record = sampleRecord("101.1.2031", 80, 5.0, Bgu4uGradeStatus.GRADED).copy(year = 2026, semester = 2)
        val exams = listOf(
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "א'", examGrade = 74.0, finalGrade = 80.0),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "ב'", examGrade = null, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "בוחן 1", examGrade = 88.0, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "בוחן 2", examGrade = 65.5, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "מיוחד", examGrade = null, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ה סמסטר א'", "א'", examGrade = 50.0, finalGrade = 50.0),
        )

        val matched = Bgu4uRules.matchGezerExamsForCourse(record, exams)
        assertEquals(5, matched.size) // excludes 2025 semester retake

        // Moed B must NOT match "בוחן 1" (which contains Hebrew letter 'ב')!
        val moedB = Bgu4uRules.findMatchingGezerExam(matched, Bgu4uSittingType.MOED_B)
        assertNotNull(moedB)
        assertNull(moedB!!.examGradeValue)

        val midterm1 = Bgu4uRules.findMatchingGezerExam(matched, Bgu4uSittingType.MIDTERM, midtermNumber = 1)
        assertEquals(88.0, midterm1!!.examGradeValue!!, 0.01)

        val midterm2 = Bgu4uRules.findMatchingGezerExam(matched, Bgu4uSittingType.MIDTERM, midtermNumber = 2)
        assertEquals(65.5, midterm2!!.examGradeValue!!, 0.01)

        val moedC = Bgu4uRules.findMatchingGezerExam(matched, Bgu4uSittingType.MOED_C)
        assertEquals("מיוחד", moedC!!.moed)
    }

    @Test
    fun buildCourseSittingChips_prefersRawExamGradeAndIncludesMidterms() {
        val transcriptMoeds = listOf(
            Bgu4uMoedGrade(termName = "מועד א'", moedNumber = 1, gradeText = "92", numericGrade = 92),
            Bgu4uMoedGrade(termName = "מועד ב'", moedNumber = 2, gradeText = "94", numericGrade = 94),
        )
        val gezerExams = listOf(
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "א'", examGrade = 89.0, finalGrade = 92.0),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "בוחן 1", examGrade = 76.0, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "בוחן 2", examGrade = 55.7, finalGrade = null),
        )

        val chips = Bgu4uRules.buildCourseSittingChips(transcriptMoeds, gezerExams)
        assertEquals(4, chips.size)

        // Moed A shows raw exam grade (89), NOT final grade (92), and carries Gezer target ID for jump
        assertEquals(
            Bgu4uSittingChip(
                label = "מועד א'",
                gradeText = "89",
                kind = Bgu4uSittingChipKind.EXAM,
                gezerExamId = "10112031_שנה\"ל תשפ''ו סמסטר ב'_א'",
                gezerSemesterTitle = "שנה\"ל תשפ''ו סמסטר ב'",
            ),
            chips[0],
        )
        // Moed B has no Gezer exam grade -> explicitly labeled as final grade ("סופי ב'"), non-clickable
        assertEquals(Bgu4uSittingChip("סופי ב'", "94", Bgu4uSittingChipKind.FINAL_MOED), chips[1])
        // Midterms included in order with Gezer target IDs
        assertEquals(
            Bgu4uSittingChip(
                label = "בוחן 1",
                gradeText = "76",
                kind = Bgu4uSittingChipKind.MIDTERM,
                gezerExamId = "10112031_שנה\"ל תשפ''ו סמסטר ב'_בוחן 1",
                gezerSemesterTitle = "שנה\"ל תשפ''ו סמסטר ב'",
            ),
            chips[2],
        )
        assertEquals(
            Bgu4uSittingChip(
                label = "בוחן 2",
                gradeText = "55.7",
                kind = Bgu4uSittingChipKind.MIDTERM,
                gezerExamId = "10112031_שנה\"ל תשפ''ו סמסטר ב'_בוחן 2",
                gezerSemesterTitle = "שנה\"ל תשפ''ו סמסטר ב'",
            ),
            chips[3],
        )
    }

    @Test
    fun buildDistributionShareCaption_formatsStatsWithoutPersonalData() {
        val caption = Bgu4uRules.buildDistributionShareCaption(
            courseTitle = "קורס לדוגמה",
            courseCode = "101.1.2031",
            semesterLabel = "תשפ\"ו · ב'",
            displayTitle = "ציון בחינה/עבודה · מועד א'",
            mean = 75.5,
            stdDev = 12.25,
            totalExaminees = 180,
            passRatePercent = 88.9,
        )
        assertEquals(
            "קורס לדוגמה (101.1.2031 · תשפ\"ו · ב')\n" +
                "ציון בחינה/עבודה · מועד א'\n" +
                "ממוצע 75.50 · סטיית תקן 12.25 · 180 נבחנים · 88.9% עוברים",
            caption,
        )
    }

    @Test
    fun buildAvailableCohorts_deduplicatesPage22Code11AndHandlesAsymmetricSources() {
        // 1. Ongoing (PENDING) course with only midterm graded (Gezer "בוחן 1" + Page 22 "11(בוחן 1)")
        //    plus ungraded Gezer Moed A/B/מיוחד placeholders -> ONLY one "בוחן 1" tab!
        val ongoingGezer = listOf(
            sampleGezerExam("10112031", "שנה\"ל תשפ''ז סמסטר א'", "א'", examGrade = null, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ז סמסטר א'", "ב'", examGrade = null, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ז סמסטר א'", "מיוחד", examGrade = null, finalGrade = null),
            sampleGezerExam("10112031", "שנה\"ל תשפ''ז סמסטר א'", "בוחן 1", examGrade = 84.0, finalGrade = null),
        )
        val ongoingPage22 = listOf(
            ParsedPage22ExamRow(
                moedLabel = "11(בוחן 1)",
                moedNumber = null,
                sittingType = Bgu4uSittingType.MIDTERM,
                midtermNumber = 1,
                examDate = "10/12/2026",
                examGrade = 84.0,
                finalGrade = null,
                examDistributionId = "900001",
                finalDistributionId = null,
                lecturerNote = null,
            ),
        )
        val ongoingCohorts = Bgu4uRules.buildAvailableCohorts(
            status = Bgu4uGradeStatus.PENDING,
            moedGrades = emptyList(),
            matchedGezerExams = ongoingGezer,
            page22Rows = ongoingPage22,
        )
        assertEquals(listOf("MIDTERM_1"), ongoingCohorts.map { it.id })
        assertEquals("בוחן 1", ongoingCohorts.first().label)
        assertEquals("MIDTERM_1", Bgu4uRules.resolveInitialCohort(Bgu4uGradeStatus.PENDING, ongoingCohorts).id)

        // 2. Gezer-only graded Moed A on an ongoing course (not yet in BGU4U transcript or Page 22)
        val gezerOnlyCohorts = Bgu4uRules.buildAvailableCohorts(
            status = Bgu4uGradeStatus.PENDING,
            moedGrades = emptyList(),
            matchedGezerExams = listOf(
                sampleGezerExam("10112031", "שנה\"ל תשפ''ז סמסטר א'", "א'", examGrade = 88.0, finalGrade = null),
            ),
            page22Rows = emptyList(),
        )
        assertEquals(listOf("MOED_A"), gezerOnlyCohorts.map { it.id })
        assertEquals("MOED_A", Bgu4uRules.resolveInitialCohort(Bgu4uGradeStatus.PENDING, gezerOnlyCohorts).id)

        // 3. BGU4U-only completed course (empty Gezer list, Page 22 has Moed C + Midterm 1)
        val bgu4uOnlyCohorts = Bgu4uRules.buildAvailableCohorts(
            status = Bgu4uGradeStatus.GRADED,
            moedGrades = listOf(Bgu4uMoedGrade("מועד א'", 1, "90", 90)),
            matchedGezerExams = emptyList(),
            page22Rows = listOf(
                ParsedPage22ExamRow(
                    moedLabel = "3(ג')",
                    moedNumber = 3,
                    sittingType = Bgu4uSittingType.MOED_C,
                    midtermNumber = null,
                    examDate = null,
                    examGrade = null,
                    finalGrade = null,
                    examDistributionId = "900003",
                    finalDistributionId = "900003",
                    lecturerNote = null,
                ),
            ),
        )
        assertEquals(listOf("ALL", "MOED_A", "MOED_B", "MOED_C"), bgu4uOnlyCohorts.map { it.id })

        // 4. Completed course with empty ungraded Gezer "מיוחד" placeholder -> does NOT add Moed C
        val noSpuriousMoedC = Bgu4uRules.buildAvailableCohorts(
            status = Bgu4uGradeStatus.GRADED,
            moedGrades = listOf(Bgu4uMoedGrade("מועד א'", 1, "88", 88)),
            matchedGezerExams = listOf(
                sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "א'", examGrade = 85.0, finalGrade = 88.0),
                sampleGezerExam("10112031", "שנה\"ל תשפ''ו סמסטר ב'", "מיוחד", examGrade = null, finalGrade = null),
            ),
            page22Rows = emptyList(),
        )
        assertEquals(listOf("ALL", "MOED_A", "MOED_B"), noSpuriousMoedC.map { it.id })
    }

    @Test
    fun formatShareBannerText_removesLecturerAttributionAndKeepsRest() {
        assertEquals(
            "ציון בחינה/עבודה · מועד א' · התפלגות בחינה",
            Bgu4uRules.formatShareBannerText(
                displayTitle = "ציון בחינה/עבודה · מועד א'",
                sourceSubtitle = "כפי שדווח ע\"י המרצה · התפלגות בחינה",
            ),
        )
        assertEquals(
            "ציון בחינה · בוחן 1 · התפלגות בוחן",
            Bgu4uRules.formatShareBannerText(
                displayTitle = "ציון בחינה · בוחן 1",
                sourceSubtitle = "כפי שדווח ע\"י המרצה · התפלגות בוחן",
            ),
        )
        assertEquals(
            "ציון סופי · כלל הנבחנים · מנהל תלמידים · דוח רשמי (PDF)",
            Bgu4uRules.formatShareBannerText(
                displayTitle = "ציון סופי · כלל הנבחנים",
                sourceSubtitle = "מנהל תלמידים · דוח רשמי (PDF)",
            ),
        )
    }

    @Test
    fun findGezerExamForDistributionCohort_resolvesExactSittingAndMidterm2() {
        val exams = listOf(
            sampleGezerExam("10112099", "שנה\"ל תשפ''ו סמסטר ב'", "א'", examGrade = 81.5, finalGrade = 83.0),
            sampleGezerExam("10112099", "שנה\"ל תשפ''ו סמסטר ב'", "ב'", examGrade = null, finalGrade = null),
            sampleGezerExam("10112099", "שנה\"ל תשפ''ו סמסטר ב'", "בוחן 1", examGrade = 88.0, finalGrade = null),
            sampleGezerExam("10112099", "שנה\"ל תשפ''ו סמסטר ב'", "בוחן 2", examGrade = 72.5, finalGrade = null),
        )

        assertEquals(
            "א'",
            Bgu4uRules.findGezerExamForDistributionCohort(exams, DistributionCohortOption.ALL)?.moed,
        )
        assertEquals(
            "ב'",
            Bgu4uRules.findGezerExamForDistributionCohort(exams, DistributionCohortOption.MOED_B)?.moed,
        )
        assertEquals(
            "בוחן 1",
            Bgu4uRules.findGezerExamForDistributionCohort(exams, DistributionCohortOption.midterm(1))?.moed,
        )
        assertEquals(
            "בוחן 2",
            Bgu4uRules.findGezerExamForDistributionCohort(exams, DistributionCohortOption.midterm(2))?.moed,
        )
    }

    @Test
    fun fromCourseNumber8ToCode_andMatchBgu4uRecord_scopesStrictlyBySemester() {
        assertEquals("202.1.2011", Bgu4uRules.fromCourseNumber8ToCode("20212011"))
        assertEquals("202.1.2011", Bgu4uRules.fromCourseNumber8ToCode("202.1.2011"))
        assertNull(Bgu4uRules.fromCourseNumber8ToCode("12345"))

        val sem1Record = sampleRecord("202.1.2011", 72, 4.0, Bgu4uGradeStatus.GRADED).copy(year = 2025, semester = 1)
        val sem2Record = sampleRecord("202.1.2011", 91, 4.0, Bgu4uGradeStatus.GRADED).copy(year = 2026, semester = 2)

        val matched = Bgu4uRules.matchBgu4uRecordForGezerCourse(
            courseNumber = "20212011",
            semesterTitle = "שנה\"ל תשפ''ו סמסטר ב'",
            bgu4uCourses = listOf(sem1Record, sem2Record),
        )
        assertEquals(91, matched?.numericGrade)

        // Never leak a retake grade from another semester when target semester is missing
        val unmatched = Bgu4uRules.matchBgu4uRecordForGezerCourse(
            courseNumber = "20212011",
            semesterTitle = "שנה\"ל תשפ''ו סמסטר א'",
            bgu4uCourses = listOf(sem1Record, sem2Record),
        )
        assertNull(unmatched)
    }

    @Test
    fun gezerBgu4uFallbackGrades_populatesMissingGezerGradesWithoutOverridingExisting() {
        val moedJson = Bgu4uRules.encodeMoedGrades(
            listOf(
                Bgu4uMoedGrade(termName = "מועד א'", moedNumber = 1, gradeText = "84", numericGrade = 84),
                Bgu4uMoedGrade(termName = "מועד ב'", moedNumber = 2, gradeText = "93", numericGrade = 93),
            ),
        )
        val bgu4uRecord = sampleRecord("202.1.2011", 93, 4.0, Bgu4uGradeStatus.GRADED)
            .copy(year = 2026, semester = 2, moedGradesJson = moedJson)

        val fallbackCourse = Bgu4uRules.resolveBgu4uCourseFallbackGrade(bgu4uRecord)
        assertEquals(GezerBgu4uGradeFallback("93", 93.0), fallbackCourse)

        val passRecord = sampleRecord("202.1.0001", null, 2.0, Bgu4uGradeStatus.PASS)
        assertEquals(GezerBgu4uGradeFallback("עובר", null), Bgu4uRules.resolveBgu4uCourseFallbackGrade(passRecord))

        // Gezer sitting already graded -> never overridden by BGU4U
        val gradedMoedA = sampleGezerExam("20212011", "שנה\"ל תשפ''ו סמסטר ב'", "א'", examGrade = 80.0, finalGrade = 84.0)
        assertNull(Bgu4uRules.resolveBgu4uSittingFallbackGrade(gradedMoedA, bgu4uRecord))

        // Gezer sitting NOT graded -> brings BGU4U moed B grade
        val ungradedMoedB = sampleGezerExam("20212011", "שנה\"ל תשפ''ו סמסטר ב'", "ב'", examGrade = null, finalGrade = null)
        assertEquals("93", Bgu4uRules.resolveBgu4uSittingFallbackGrade(ungradedMoedB, bgu4uRecord))

        // Midterms (בוחן) must never receive a moed final grade fallback
        val ungradedMidterm = sampleGezerExam("20212011", "שנה\"ל תשפ''ו סמסטר ב'", "בוחן 1", examGrade = null, finalGrade = null)
        assertNull(Bgu4uRules.resolveBgu4uSittingFallbackGrade(ungradedMidterm, bgu4uRecord))

        // Visibility collector keeps ungraded Gezer rows that have BGU4U grades
        val ungradedMoedA = sampleGezerExam("20212011", "שנה\"ל תשפ''ו סמסטר ב'", "א'", examGrade = null, finalGrade = null)
        val fallbackIds = Bgu4uRules.collectGezerExamIdsWithBgu4uFallback(
            exams = listOf(ungradedMoedA, ungradedMoedB, ungradedMidterm),
            bgu4uCourses = listOf(bgu4uRecord),
        )
        assertEquals(setOf(ungradedMoedA.id, ungradedMoedB.id), fallbackIds)

        // Course with final BGU4U grade but no moed breakdown (e.g. project/paper) keeps its primary sitting visible
        val paperRecord = sampleRecord("232.1.4001", 96, 4.0, Bgu4uGradeStatus.GRADED)
            .copy(year = 2026, semester = 2, moedGradesJson = "[]")
        val paperMoedA = sampleGezerExam("23214001", "שנה\"ל תשפ''ו סמסטר ב'", "א'", examGrade = null, finalGrade = null)
        val paperMoedB = sampleGezerExam("23214001", "שנה\"ל תשפ''ו סמסטר ב'", "ב'", examGrade = null, finalGrade = null)
        val paperFallbackIds = Bgu4uRules.collectGezerExamIdsWithBgu4uFallback(
            exams = listOf(paperMoedB, paperMoedA),
            bgu4uCourses = listOf(paperRecord),
        )
        assertEquals(setOf(paperMoedA.id), paperFallbackIds)
    }

    @Test
    fun resolveGezerCourseDistributionTarget_checksEligibilityAndResolvesCode() {
        val sem = "שנה\"ל תשפ''ו סמסטר ב'"
        val gradedMidterm = sampleGezerExam("23212081", sem, "בוחן 1", examGrade = 85.0, finalGrade = null)
        val ungradedMoedA = sampleGezerExam("23212081", sem, "א'", examGrade = null, finalGrade = null)

        // Graded midterm in Gezer -> eligible even without matched BGU4U record
        val fromGezerOnly = Bgu4uRules.resolveGezerCourseDistributionTarget(
            semesterTitle = sem,
            courseNumber = "23212081",
            sittings = listOf(gradedMidterm),
            matchedBgu4u = null,
        )
        assertEquals(GezerCourseDistributionTarget("232.1.2081", 2026, 2), fromGezerOnly)

        // Ungraded Gezer + no BGU4U -> not eligible
        assertNull(
            Bgu4uRules.resolveGezerCourseDistributionTarget(
                semesterTitle = sem,
                courseNumber = "23212081",
                sittings = listOf(ungradedMoedA),
                matchedBgu4u = null,
            ),
        )

        // Ungraded Gezer + graded BGU4U -> eligible using BGU4U code/term
        val bgu4uGraded = sampleRecord("232.1.2081", 89, 4.0, Bgu4uGradeStatus.GRADED)
            .copy(year = 2026, semester = 2)
        assertEquals(
            GezerCourseDistributionTarget("232.1.2081", 2026, 2),
            Bgu4uRules.resolveGezerCourseDistributionTarget(
                semesterTitle = sem,
                courseNumber = "23212081",
                sittings = listOf(ungradedMoedA),
                matchedBgu4u = bgu4uGraded,
            ),
        )

        // PASS-only BGU4U with no numeric Gezer grade -> not eligible
        val bgu4uPass = sampleRecord("232.1.0001", null, 2.0, Bgu4uGradeStatus.PASS)
            .copy(year = 2026, semester = 2)
        assertNull(
            Bgu4uRules.resolveGezerCourseDistributionTarget(
                semesterTitle = sem,
                courseNumber = "23210001",
                sittings = listOf(ungradedMoedA),
                matchedBgu4u = bgu4uPass,
            ),
        )
    }

    @Test
    fun computeGradeBandShares_andMultiYearSummary_computesWeightedStatsAndSeasonInsight() {
        val bucketsA = listOf(
            GradeDistributionBucket("0-55", 10),
            GradeDistributionBucket("56-59", 5),
            GradeDistributionBucket("60-64", 5),
            GradeDistributionBucket("65-69", 5),
            GradeDistributionBucket("70-74", 5),
            GradeDistributionBucket("75-79", 15),
            GradeDistributionBucket("80-84", 15),
            GradeDistributionBucket("85-89", 15),
            GradeDistributionBucket("90-94", 15),
            GradeDistributionBucket("94<", 10),
        )
        val bands = Bgu4uRules.computeGradeBandShares(bucketsA, totalExaminees = 100)
        assertNotNull(bands)
        assertEquals(10f, bands!!.failPct, 0.01f)
        assertEquals(20f, bands.lowPct, 0.01f)
        assertEquals(45f, bands.midPct, 0.01f)
        assertEquals(25f, bands.highPct, 0.01f)

        val bucketsB = listOf(
            GradeDistributionBucket("0-55", 20),
            GradeDistributionBucket("56-59", 10),
            GradeDistributionBucket("60-64", 10),
            GradeDistributionBucket("65-69", 10),
            GradeDistributionBucket("70-74", 10),
            GradeDistributionBucket("75-79", 10),
            GradeDistributionBucket("80-84", 10),
            GradeDistributionBucket("85-89", 10),
            GradeDistributionBucket("90-94", 5),
            GradeDistributionBucket("94<", 5),
        )

        val summary = Bgu4uRules.computeMultiYearSummary(
            rows = listOf(
                MultiYearRowMetrics(semester = 1, mean = 80.0, totalExaminees = 100, buckets = bucketsA),
                MultiYearRowMetrics(semester = 1, mean = 82.0, totalExaminees = 100, buckets = bucketsA),
                MultiYearRowMetrics(semester = 2, mean = 72.0, totalExaminees = 100, buckets = bucketsB),
                MultiYearRowMetrics(semester = 2, mean = 70.0, totalExaminees = 100, buckets = bucketsB),
            ),
            showSeasonInsight = true,
        )
        assertNotNull(summary)
        summary!!
        assertEquals(4, summary.loadedTermCount)
        assertEquals(400, summary.totalExaminees)
        assertEquals(76.0, summary.weightedMean!!, 0.01)
        assertEquals(70.0, summary.minMean!!, 0.01)
        assertEquals(82.0, summary.maxMean!!, 0.01)
        assertEquals(85.0, summary.combinedPassRatePercent!!, 0.01)
        assertEquals(17.5, summary.combinedHigh90Percent!!, 0.01)
        assertNotNull(summary.seasonGapInsightHe)
        assertEquals(true, summary.seasonGapInsightHe!!.contains("סמסטר א'"))
    }

    @Test
    fun findChangedCourseTerms_andFormatHebrewLastUpdated_workAccurately() {
        val unchanged = sampleRecord("202.1.2011", 88, 4.0, Bgu4uGradeStatus.GRADED)
        val appealedPrev = sampleRecord("232.1.3051", 75, 4.0, Bgu4uGradeStatus.GRADED)
        val appealedNext = appealedPrev.copy(numericGrade = 79, gradeRaw = "79")
        val newlyGraded = sampleRecord("232.1.2081", 92, 5.0, Bgu4uGradeStatus.GRADED)

        val changed = Bgu4uRules.findChangedCourseTerms(
            previous = listOf(unchanged, appealedPrev),
            incoming = listOf(unchanged, appealedNext, newlyGraded),
        )
        assertEquals(
            setOf(
                Triple("232.1.3051", 2026, 1),
                Triple("232.1.2081", 2026, 1),
            ),
            changed,
        )

        // Initial cold sync (empty previous) does not trigger redundant invalidations
        assertEquals(
            emptySet<Triple<String, Int, Int>>(),
            Bgu4uRules.findChangedCourseTerms(previous = emptyList(), incoming = listOf(unchanged)),
        )

        val now = 1_800_000_000_000L
        assertEquals("עכשיו", Bgu4uRules.formatHebrewLastUpdated(now - 20_000L, now))
        assertEquals("לפני 12 דק'", Bgu4uRules.formatHebrewLastUpdated(now - 12 * 60_000L, now))
        assertEquals("לפני שעה", Bgu4uRules.formatHebrewLastUpdated(now - 65 * 60_000L, now))
        assertEquals("לפני שעתיים", Bgu4uRules.formatHebrewLastUpdated(now - 125 * 60_000L, now))
        assertEquals("אתמול", Bgu4uRules.formatHebrewLastUpdated(now - 26 * 3_600_000L, now))
    }

    private fun sampleGezerExam(
        courseNumber: String,
        semesterTitle: String,
        moed: String,
        examGrade: Double?,
        finalGrade: Double?,
    ) = ExamRecordEntity(
        id = "${courseNumber}_${semesterTitle}_$moed",
        semesterOrder = 0,
        semesterTitle = semesterTitle,
        courseNumber = courseNumber,
        courseName = "קורס לדוגמה",
        groupNumber = "1",
        examPeriod = "",
        moed = moed,
        examDateText = "01.07.2026",
        examDateEpochDay = null,
        notebookStatus = "NONE",
        notebookStatusText = "",
        scanInputName = null,
        scanInputValue = null,
        examGradeText = examGrade?.toString(),
        examGradeValue = examGrade,
        finalGradeText = finalGrade?.toString(),
        finalGradeValue = finalGrade,
        gradeStatus = if (examGrade != null) "GRADED" else "NONE",
        gradeStatusText = "",
        publishedAtText = "",
        publishedAtEpochMs = 0L,
        localPdfPath = null,
        rowOrder = 0,
        lastSyncedAt = 1L,
    )

    private fun sampleRecord(
        code: String,
        grade: Int?,
        credits: Double,
        status: Bgu4uGradeStatus,
    ) = Bgu4uCourseRecordEntity(
        id = "2026_1_$code",
        degreeCode = "1",
        year = 2026,
        semester = 1,
        rowOrder = 0,
        courseCode = code,
        courseNumber8 = Bgu4uRules.toCourseNumber8(code),
        groupNumber = "1",
        titleHe = "קורס",
        titleEn = "Course",
        lecturerHe = null,
        lecturerEn = "",
        courseType = "Lecture",
        gradeRaw = grade?.toString() ?: "====",
        numericGrade = grade,
        gradeStatus = status.name,
        credits = credits,
        hours = credits,
        moedGradesJson = "[]",
        lastSyncedAt = 1L,
    )
}
