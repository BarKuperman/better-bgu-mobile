package com.betterbgu.app.core.bgu4u

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.core.network.bgu4u.Bgu4uMoedGrade
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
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

        // Moed A shows raw exam grade (89), NOT final grade (92)
        assertEquals(Bgu4uSittingChip("מועד א'", "89", Bgu4uSittingChipKind.EXAM), chips[0])
        // Moed B has no Gezer exam grade -> explicitly labeled as final grade ("סופי ב'")
        assertEquals(Bgu4uSittingChip("סופי ב'", "94", Bgu4uSittingChipKind.FINAL_MOED), chips[1])
        // Midterms included in order
        assertEquals(Bgu4uSittingChip("בוחן 1", "76", Bgu4uSittingChipKind.MIDTERM), chips[2])
        assertEquals(Bgu4uSittingChip("בוחן 2", "55.7", Bgu4uSittingChipKind.MIDTERM), chips[3])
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
