package com.betterbgu.app.core.network.bgu4u

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Bgu4uPdfParsersTest {

    @Test
    fun parseDistributionPdfText_parsesAllBucketsAndStats() {
        val text = """
            2026/1 (ציון סופי לכלל הנבחנים)   קורס 101.1.2031 -מערכות הפעלה
            12 0-55
            4 56-59
            9 60-64
            15 65-69
            22 70-74
            28 75-79
            30 80-84
            18 85-89
            14 90-94
            8 94<
            160 סך תלמידים
            ממוצע 79.25
            סטיית תקן 11.40
        """.trimIndent()

        val dist = Bgu4uPdfParsers.parseDistributionPdfText(text)
        assertNotNull(dist)
        dist!!
        assertEquals(2026, dist.year)
        assertEquals(1, dist.semester)
        assertEquals("101.1.2031", dist.courseCode)
        assertEquals("מערכות הפעלה", dist.courseName)
        assertEquals(160, dist.totalExaminees)
        assertEquals(79.25, dist.mean!!, 0.001)
        assertEquals(11.40, dist.stdDev!!, 0.001)
        assertEquals(10, dist.buckets.size)
        assertEquals(12, dist.buckets[0].count)
        assertEquals(8, dist.buckets[9].count)
    }

    @Test
    fun parseDistributionPdfText_zeroFillsOmittedBucketAndReturnsNullForBlank() {
        val moedAText = """
            2026/1 (ציון סופי לנבחני מועד א)   קורס 101.1.2031 -מערכות הפעלה
            11 0-55
            9 60-64
            20 75-79
            40 סך תלמידים
            ממוצע 71.50
            סטיית תקן 13.00
        """.trimIndent()

        val dist = Bgu4uPdfParsers.parseDistributionPdfText(moedAText)
        assertNotNull(dist)
        dist!!
        assertEquals(10, dist.buckets.size)
        assertEquals(0, dist.buckets[1].count) // 56-59 omitted
        assertEquals(9, dist.buckets[2].count) // 60-64

        assertNull(Bgu4uPdfParsers.parseDistributionPdfText("   \n  "))
    }

    @Test
    fun parseEnglishTranscriptText_handlesExemptionsOngoingMoedsPassAndGpa() {
        val text = """
            Ben-Gurion University of the Negev 30/12/26 11:00:00
            Student Administration Page Number: 1
            Academic Secretariat
            To: Example Student
            ID. Number: 000000000
            Academic Record
            Year/
            Semester Group Course Course Name Lecturer  Type Grade Credits Hours Comments
            Institution: Ben-Gurion University Of The Negev
            Department: 101 Example Engineering Degree: .B.Sc in Example Engineering
             - 153.1.1051 English Advanced B *600    2 Exempt
            203.1.0111 Introduction to Physics 1- *600    0 Exempt
            Completed Studies
            2027 - 1 1 101.1.2081 Example Ongoing Course Dr. A. Example Lecture ====    2 2.5
            1 101.1.3021 Example Multi-Line Course Dr. B. Example Lecture ====  3.5 4
            Title Continuation
            2026 - 2 2 101.1.2011 Example Graded Course Dr. C. Example Lecture  85    5 6
            Term One: 85
            1 101.1.2041 Multi-Moed Course Dr. D. Example Lecture  92    5 6
            Continuation Term One: 82  Term
            Two: 91  Term Four: 92
            2025 - 2 1 101.1.0021 Example Online Course Prof. E. Example Online  400    0 0 Pass
            Course Term One:  400
            Path Credits:   60.00 Path Average:   85.50
            .B.Sc in Example Engineering - Credits: 60  Total Average: 85.50
            Note:
            * - Exemption, # - Exemption was not approved, F - Failed ,9999 - Grade not reported because of overdue tuition
            This document is for internal use only and does not constitute an official university transcript.
        """.trimIndent()

        val parsed = Bgu4uPdfParsers.parseEnglishTranscriptText(text)
        assertEquals("101 Example Engineering", parsed.departmentName)
        assertEquals("B.Sc in Example Engineering", parsed.degreeTitleEn)
        assertEquals(85.50, parsed.officialGpa!!, 0.001)
        assertEquals(60.0, parsed.officialCredits!!, 0.001)
        assertEquals(7, parsed.courses.size)

        // Exemption
        val exempt = parsed.courses[0]
        assertEquals("153.1.1051", exempt.courseCode)
        assertEquals(0, exempt.year)
        assertEquals(Bgu4uGradeStatus.EXEMPT, exempt.status)
        assertEquals(2.0, exempt.credits, 0.001)

        // Ongoing multi-line
        val ongoing = parsed.courses[3]
        assertEquals("101.1.3021", ongoing.courseCode)
        assertEquals(2027, ongoing.year)
        assertEquals(1, ongoing.semester)
        assertEquals(Bgu4uGradeStatus.PENDING, ongoing.status)
        assertEquals("Example Multi-Line Course Title Continuation", ongoing.titleEn)
        assertEquals(3.5, ongoing.credits, 0.001)

        // Multi-moed wrapped across lines
        val multiMoed = parsed.courses[5]
        assertEquals("101.1.2041", multiMoed.courseCode)
        assertEquals(92, multiMoed.numericGrade)
        assertEquals(3, multiMoed.moedGrades.size)
        assertEquals(82, multiMoed.moedGrades[0].numericGrade)
        assertEquals(91, multiMoed.moedGrades[1].numericGrade)
        assertEquals(92, multiMoed.moedGrades[2].numericGrade)

        // Pass course
        val passCourse = parsed.courses[6]
        assertEquals(Bgu4uGradeStatus.PASS, passCourse.status)
        assertNull(passCourse.numericGrade)
    }

    @Test
    fun parseHebrewTranscriptTitles_extractsHebrewTitlesAcrossBothLayouts() {
        val text = """
            30/12/26 11:00:00 אוניברסיטת בן-גוריון בנגב
            הערה שעות נק"ז ציון הוראה שם מרצה שם קורס קורס קבוצה ושנה
            פטור 2  600* אנגלית מתקדמים ב  153.1.1051  -
            2.5 2  ==== ש  ד"ר א. כהן תכנות מערכות מתקדם 101.1.2081 1 2027 - 1
            6 ש  85   5 ד"ר ס. בן דניאל מודלים חישוביים 101.1.2011 2 2026 - 2
            6 ש  92   5 ד"ר ג. לוי 101.1.2041 ניתוח ועיצוב מערכות תוכנה 1
            עובר 0 קמ  400  0 הכרת הספריה 299.1.1121 1
            תואר ראשון בהנדסה לדוגמה - נק"ז מצטבר : 60  ממוצע מצטבר : 85.50
        """.trimIndent()

        val overlay = Bgu4uPdfParsers.parseHebrewTranscriptTitles(text)
        assertEquals("תואר ראשון בהנדסה לדוגמה", overlay.degreeTitleHe)
        assertEquals("אנגלית מתקדמים ב", overlay.coursesByCode["153.1.1051"]?.titleHe)
        assertEquals("תכנות מערכות מתקדם", overlay.coursesByCode["101.1.2081"]?.titleHe)
        assertEquals("ד\"ר א. כהן", overlay.coursesByCode["101.1.2081"]?.lecturerHe)
        assertEquals("מודלים חישוביים", overlay.coursesByCode["101.1.2011"]?.titleHe)
        assertEquals("ד\"ר ס. בן דניאל", overlay.coursesByCode["101.1.2011"]?.lecturerHe)
        assertEquals("ניתוח ועיצוב מערכות תוכנה", overlay.coursesByCode["101.1.2041"]?.titleHe)
        assertEquals("ד\"ר ג. לוי", overlay.coursesByCode["101.1.2041"]?.lecturerHe)
        assertEquals("הכרת הספריה", overlay.coursesByCode["299.1.1121"]?.titleHe)
    }
}
