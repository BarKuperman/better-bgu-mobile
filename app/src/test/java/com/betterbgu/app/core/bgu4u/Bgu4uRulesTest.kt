package com.betterbgu.app.core.bgu4u

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
