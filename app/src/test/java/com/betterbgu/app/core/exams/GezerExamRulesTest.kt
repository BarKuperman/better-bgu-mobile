package com.betterbgu.app.core.exams

import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.settings.AcademicYearFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GezerExamRulesTest {

    private fun sampleExam(
        id: String = "id1",
        semesterOrder: Int = 0,
        semesterTitle: String = "שנה\"ל תשפ''ז סמסטר א'",
        courseNumber: String = "20212011",
        courseName: String = "מודלים חישוביים",
        moed: String = "א'",
        examDateText: String = "05.02.2027",
        examDateEpochDay: Long? = LocalDate.of(2027, 2, 5).toEpochDay(),
        gradeStatus: String = ExamGradeStatus.PENDING,
        examGradeValue: Double? = null,
        finalGradeValue: Double? = null,
        publishedAtEpochMs: Long = 0L,
    ) = ExamRecordEntity(
        id = id,
        semesterOrder = semesterOrder,
        semesterTitle = semesterTitle,
        courseNumber = courseNumber,
        courseName = courseName,
        groupNumber = "1",
        examPeriod = "תום לימודים סמסטר א'",
        moed = moed,
        examDateText = examDateText,
        examDateEpochDay = examDateEpochDay,
        notebookStatus = ExamNotebookStatus.UPCOMING,
        notebookStatusText = "",
        scanInputName = null,
        scanInputValue = null,
        examGradeText = examGradeValue?.toString(),
        examGradeValue = examGradeValue,
        finalGradeText = finalGradeValue?.toString(),
        finalGradeValue = finalGradeValue,
        gradeStatus = gradeStatus,
        gradeStatusText = "",
        publishedAtText = "",
        publishedAtEpochMs = publishedAtEpochMs,
        localPdfPath = null,
        rowOrder = 0,
        lastSyncedAt = 1L,
    )

    @Test
    fun `selectUpcomingScheduled excludes past, unscheduled, and paper rows and orders chronologically`() {
        val today = LocalDate.of(2027, 1, 10).toEpochDay()
        val exams = listOf(
            sampleExam(id = "past", examDateEpochDay = LocalDate.of(2027, 1, 9).toEpochDay()),
            sampleExam(id = "later", examDateEpochDay = LocalDate.of(2027, 2, 20).toEpochDay()),
            sampleExam(id = "unscheduled", examDateText = "טרם שובצה", examDateEpochDay = null),
            sampleExam(id = "paper", examDateText = "עבודה", examDateEpochDay = null),
            sampleExam(id = "soon", examDateEpochDay = LocalDate.of(2027, 1, 10).toEpochDay()),
        )

        val upcoming = GezerExamRules.selectUpcomingScheduled(exams, todayEpochDay = today)
        assertEquals(listOf("soon", "later"), upcoming.map { it.id })
    }

    @Test
    fun `extractMoedOptions orders canonically and defaultSelectedMoeds selects Moed A and quizzes only`() {
        val upcoming = listOf(
            sampleExam(id = "1", moed = "ב'"),
            sampleExam(id = "2", moed = "בוחן 2"),
            sampleExam(id = "3", moed = "א'"),
            sampleExam(id = "4", moed = "מיוחד"),
            sampleExam(id = "5", moed = "בוחן 1"),
            sampleExam(id = "6", moed = "א'"),
        )

        val options = GezerExamRules.extractMoedOptions(upcoming)
        assertEquals(listOf("א'", "ב'", "מיוחד", "בוחן 1", "בוחן 2"), options.map { it.moed })
        assertEquals(2, options.first { it.moed == "א'" }.count)

        val defaults = GezerExamRules.defaultSelectedMoeds(options)
        assertEquals(setOf("א'", "בוחן 1", "בוחן 2"), defaults)

        val filtered = GezerExamRules.filterUpcomingBySelectedMoeds(upcoming, setOf("א'", "בוחן 1"))
        assertEquals(setOf("3", "5", "6"), filtered.map { it.id }.toSet())
    }

    @Test
    fun `filterForGradesView hides unattempted and unscheduled placeholders unless showAllMoeds is true`() {
        val rows = listOf(
            sampleExam(id = "graded", gradeStatus = ExamGradeStatus.GRADED, finalGradeValue = 90.0),
            sampleExam(id = "not_reported", moed = "ב'", gradeStatus = ExamGradeStatus.NOT_REPORTED),
            sampleExam(id = "unscheduled_special", moed = "מיוחד", examDateEpochDay = null, gradeStatus = ExamGradeStatus.PENDING),
        )

        val clean = GezerExamRules.filterForGradesView(rows, selectedSemesterTitle = null, showAllMoeds = false)
        assertEquals(listOf("graded"), clean.map { it.id })

        val all = GezerExamRules.filterForGradesView(rows, selectedSemesterTitle = null, showAllMoeds = true)
        assertEquals(3, all.size)
    }

    @Test
    fun `computeSemesterSummary uses latest graded moed per course for unweighted average`() {
        val exams = listOf(
            sampleExam(
                id = "c1_a",
                courseNumber = "37213401",
                moed = "א'",
                examDateEpochDay = LocalDate.of(2026, 7, 15).toEpochDay(),
                gradeStatus = ExamGradeStatus.GRADED,
                finalGradeValue = 92.0,
            ),
            sampleExam(
                id = "c1_b",
                courseNumber = "37213401",
                moed = "ב'",
                examDateEpochDay = LocalDate.of(2026, 8, 2).toEpochDay(),
                gradeStatus = ExamGradeStatus.GRADED,
                finalGradeValue = 91.0,
            ),
            sampleExam(
                id = "c2_a",
                courseNumber = "20212011",
                moed = "א'",
                examDateEpochDay = LocalDate.of(2026, 7, 7).toEpochDay(),
                gradeStatus = ExamGradeStatus.GRADED,
                finalGradeValue = 75.0,
            ),
        )

        val summary = GezerExamRules.computeSemesterSummary("שנה\"ל תשפ''ו סמסטר ב'", exams)
        assertEquals(2, summary.gradedCourseCount)
        // Latest sitting for 37213401 is 91.0 + 75.0 = 166 / 2 = 83.0
        assertEquals(83.0, summary.unweightedAverage!!, 0.001)
        assertEquals(1, summary.count90Plus)
        assertEquals(0, summary.count80To89)
        assertEquals(1, summary.countBelow80)
    }

    @Test
    fun `toggleUpcomingMoedFilter supports multi-select and normalizes all-selected back to All`() {
        val all = setOf("א'", "ב'", "בוחן 1")
        val s1 = GezerExamRules.toggleUpcomingMoedFilter(emptySet(), "א'", all)
        assertEquals(setOf("א'"), s1)

        val s2 = GezerExamRules.toggleUpcomingMoedFilter(s1, "בוחן 1", all)
        assertEquals(setOf("א'", "בוחן 1"), s2)

        // Selecting the final remaining option normalizes back to emptySet() ("All")
        val s3 = GezerExamRules.toggleUpcomingMoedFilter(s2, "ב'", all)
        assertTrue(s3.isEmpty())

        // Tapping "All" (null) always resets
        assertTrue(GezerExamRules.toggleUpcomingMoedFilter(s2, null, all).isEmpty())
    }

    @Test
    fun `groupGradesByCourse groups sittings under one course card and defaultGradesSemesterTitle picks latest graded`() {
        val ungradedCurrent = sampleExam(
            id = "cur1",
            semesterOrder = 0,
            semesterTitle = "שנה\"ל תשפ''ז סמסטר א'",
            gradeStatus = ExamGradeStatus.PENDING,
        )
        val gradedQuiz = sampleExam(
            id = "g_q1",
            semesterOrder = 2,
            semesterTitle = "שנה\"ל תשפ''ו סמסטר ב'",
            courseNumber = "20212011",
            courseName = "מודלים חישוביים",
            moed = "בוחן 1",
            examDateEpochDay = LocalDate.of(2026, 5, 15).toEpochDay(),
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 76.0,
            finalGradeValue = null,
        )
        val gradedFinal = sampleExam(
            id = "g_a",
            semesterOrder = 2,
            semesterTitle = "שנה\"ל תשפ''ו סמסטר ב'",
            courseNumber = "20212011",
            courseName = "מודלים חישוביים",
            moed = "א'",
            examDateEpochDay = LocalDate.of(2026, 7, 7).toEpochDay(),
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 74.4,
            finalGradeValue = 75.0,
        )

        assertEquals(
            "שנה\"ל תשפ''ו סמסטר ב'",
            GezerExamRules.defaultGradesSemesterTitle(listOf(ungradedCurrent, gradedQuiz, gradedFinal)),
        )

        val groups = GezerExamRules.groupGradesByCourse(listOf(gradedQuiz, gradedFinal))
        assertEquals(1, groups.size)
        assertEquals("75.0", groups.single().headlineGradeText)
        assertEquals(listOf("g_a", "g_q1"), groups.single().sittings.map { it.id })

        assertEquals("23/07/2026 11:56", GezerExamRules.formatShortPublishedAt("23/07/2026 11:56:11"))
        assertEquals("תשפ''ו ב'", GezerExamRules.formatShortSemesterChip("שנה\"ל תשפ''ו סמסטר ב'"))
        assertEquals("בעוד 11 ימים", GezerExamRules.formatHebrewCountdownLabel(111L, todayEpochDay = 100L))
        assertEquals("היום", GezerExamRules.formatHebrewCountdownLabel(100L, todayEpochDay = 100L))
    }

    @Test
    fun `matchMoodleCourse normalizes dotted BGU course numbers and buildSafePdfFilename omits PII`() {
        val moodleCourse = CourseEntity(
            id = 68513L,
            fullname = "מודלים חישוביים (202.1.2011)",
            shortname = "202.1.2011-2026b",
            courseCategory = "CS",
            viewUrl = "https://moodle.bgu.ac.il/moodle/course/view.php?id=68513",
            courseImage = null,
            isFavourite = true,
            isInProgress = true,
        )

        val matched = GezerExamRules.matchMoodleCourse(
            courseNumber = "20212011",
            courseName = "מודלים חישוביים",
            moodleCourses = listOf(moodleCourse),
        )
        assertNotNull(matched)
        assertEquals(68513L, matched!!.id)

        val exam = sampleExam(courseNumber = "20212011", moed = "א'", examDateEpochDay = LocalDate.of(2026, 7, 7).toEpochDay())
        val filename = GezerExamRules.buildSafePdfFilename(exam)
        assertTrue(filename.startsWith("20212011_moed_a_2026-07-07_"))
        assertTrue(filename.endsWith(".pdf"))
        assertFalse(filename.contains("999999999"))
    }

    @Test
    fun `gezerGridColumns and useCompactHorizontalSummary switch cleanly for wide tablets`() {
        assertEquals(1, GezerExamRules.gezerGridColumns(390))
        assertEquals(1, GezerExamRules.gezerGridColumns(680))
        assertEquals(2, GezerExamRules.gezerGridColumns(720))
        assertEquals(2, GezerExamRules.gezerGridColumns(1120))

        assertFalse(GezerExamRules.useCompactHorizontalSummary(680))
        assertTrue(GezerExamRules.useCompactHorizontalSummary(720))
    }

    @Test
    fun `distributeIntoBalancedColumns balances variable-height course grade cards across columns`() {
        // Simulates a tall 3-sitting course (weight 4) + four shorter courses (weights 2, 2, 2, 3)
        val courses = listOf("Models" to 4, "PPL" to 2, "Physics" to 2, "Prob" to 2, "SWDesign" to 3)
        val cols = GezerExamRules.distributeIntoBalancedColumns(
            items = courses,
            columnCount = 2,
            itemWeight = { it.second },
        )

        assertEquals(2, cols.size)
        assertEquals(listOf("Models", "Prob"), cols[0].map { it.first })
        assertEquals(listOf("PPL", "Physics", "SWDesign"), cols[1].map { it.first })

        // Single-column passthrough preserves exact order
        val single = GezerExamRules.distributeIntoBalancedColumns(courses, columnCount = 1) { it.second }
        assertEquals(1, single.size)
        assertEquals(courses, single[0])
    }

    @Test
    fun `resolveLastSyncedAtMs combines persisted and session timestamps and resets when disconnected`() {
        val older = sampleExam(id = "e1").copy(lastSyncedAt = 1_000L)
        val newer = sampleExam(id = "e2").copy(lastSyncedAt = 5_000L)

        assertEquals(0L, GezerExamRules.resolveLastSyncedAtMs(false, listOf(older, newer), 9_000L))
        assertEquals(5_000L, GezerExamRules.resolveLastSyncedAtMs(true, listOf(older, newer), 0L))
        assertEquals(9_000L, GezerExamRules.resolveLastSyncedAtMs(true, emptyList(), 9_000L))
        assertEquals(9_000L, GezerExamRules.resolveLastSyncedAtMs(true, listOf(older, newer), 9_000L))
        assertEquals(0L, GezerExamRules.resolveLastSyncedAtMs(true, emptyList(), -10L))
    }

    @Test
    fun `filterForGradesView, defaultGradesSemesterTitle, and computeSemesterSummary honor BGU4U fallback grades`() {
        val sem = "שנה\"ל תשפ''ו סמסטר ב'"
        val gezerGraded = sampleExam(
            id = "g1",
            semesterOrder = 1,
            semesterTitle = sem,
            courseNumber = "20212011",
            gradeStatus = ExamGradeStatus.GRADED,
            finalGradeValue = 80.0,
        )
        val bgu4uBackedPaper = sampleExam(
            id = "p1",
            semesterOrder = 0,
            semesterTitle = sem,
            courseNumber = "23214001",
            examDateText = "עבודה",
            examDateEpochDay = null,
            gradeStatus = ExamGradeStatus.NOT_REPORTED,
            finalGradeValue = null,
        )
        val hiddenUnattempted = sampleExam(
            id = "u1",
            semesterOrder = 0,
            semesterTitle = sem,
            courseNumber = "23214001",
            moed = "ב'",
            gradeStatus = ExamGradeStatus.NOT_REPORTED,
            finalGradeValue = null,
        )

        val fallbackIds = setOf("p1")
        val visible = GezerExamRules.filterForGradesView(
            exams = listOf(gezerGraded, bgu4uBackedPaper, hiddenUnattempted),
            selectedSemesterTitle = sem,
            showAllMoeds = false,
            bgu4uFallbackExamIds = fallbackIds,
        )
        assertEquals(setOf("g1", "p1"), visible.map { it.id }.toSet())

        // defaultGradesSemesterTitle recognizes a semester with only BGU4U-backed grades
        assertEquals(
            sem,
            GezerExamRules.defaultGradesSemesterTitle(
                exams = listOf(bgu4uBackedPaper),
                bgu4uFallbackExamIds = fallbackIds,
            ),
        )

        // computeSemesterSummary includes BGU4U fallback final grade without double-counting Gezer-graded courses
        val summary = GezerExamRules.computeSemesterSummary(
            semesterTitle = sem,
            semesterExams = listOf(gezerGraded, bgu4uBackedPaper),
            bgu4uFallbackFinalGradesByCourseKey = mapOf(
                "$sem|20212011" to 99.0, // ignored because Gezer already has 80.0
                "$sem|23214001" to 96.0, // included because Gezer has no final grade
            ),
        )
        assertEquals(2, summary.gradedCourseCount)
        assertEquals(88.0, summary.unweightedAverage!!, 0.001)
        assertEquals(1, summary.count90Plus)
        assertEquals(1, summary.count80To89)
        assertEquals(0, summary.countBelow80)
    }

    @Test
    fun `groupGradesByCourse only uses latest non-midterm finalGrade as headline grade`() {
        val sem = "שנה\"ל תשפ''ו סמסטר ב'"
        val midtermOnly = sampleExam(
            id = "mid1",
            semesterTitle = sem,
            courseNumber = "23212081",
            moed = "בוחן 1",
            examDateEpochDay = LocalDate.of(2026, 5, 10).toEpochDay(),
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 88.0,
            finalGradeValue = null,
        )
        val examWithoutFinal = sampleExam(
            id = "ex1",
            semesterTitle = sem,
            courseNumber = "23213051",
            moed = "א'",
            examDateEpochDay = LocalDate.of(2026, 7, 1).toEpochDay(),
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 74.4,
            finalGradeValue = null,
        )
        val moedA = sampleExam(
            id = "c3_a",
            semesterTitle = sem,
            courseNumber = "20212011",
            moed = "א'",
            examDateEpochDay = LocalDate.of(2026, 7, 7).toEpochDay(),
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 74.4,
            finalGradeValue = 75.0,
        )
        val moedB = sampleExam(
            id = "c3_b",
            semesterTitle = sem,
            courseNumber = "20212011",
            moed = "ב'",
            examDateEpochDay = LocalDate.of(2026, 8, 2).toEpochDay(),
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 82.0,
            finalGradeValue = 85.0,
        )

        val groups = GezerExamRules.groupGradesByCourse(listOf(midtermOnly, examWithoutFinal, moedA, moedB))
            .associateBy { it.courseNumber }

        // Midterm-only course must NOT show midterm exam score as course headline grade
        assertEquals(null, groups["23212081"]?.headlineGradeText)
        assertEquals(null, groups["23212081"]?.headlineGradeValue)

        // Exam with only ציון בחינה (no ציון סופי) must NOT show raw exam score as course headline grade
        assertEquals(null, groups["23213051"]?.headlineGradeText)
        assertEquals(null, groups["23213051"]?.headlineGradeValue)

        // Latest exam's ציון סופי wins (Moed B = 85.0 over Moed A = 75.0)
        assertEquals("85.0", groups["20212011"]?.headlineGradeText)
        assertEquals(85.0, groups["20212011"]!!.headlineGradeValue!!, 0.001)
    }

    @Test
    fun `hasExamPdfInvalidatingChange and hasExamGradeChanged detect appeals and new scans without false positives`() {
        val base = sampleExam(
            id = "e1",
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 74.4,
            finalGradeValue = 75.0,
            publishedAtEpochMs = 1_000L,
        ).copy(scanInputName = "btn_1", scanInputValue = "קובץ המחברת")

        // Unchanged row -> neither PDF nor grade invalidated
        assertFalse(GezerExamRules.hasExamPdfInvalidatingChange(base, base))
        assertFalse(GezerExamRules.hasExamGradeChanged(base, base, hadExistingExams = true))

        // Appeal changes exam grade -> invalidates BOTH cached notebook PDF and course histogram
        val appealed = base.copy(examGradeValue = 79.0, examGradeText = "79.0")
        assertTrue(GezerExamRules.hasExamPdfInvalidatingChange(base, appealed))
        assertTrue(GezerExamRules.hasExamGradeChanged(base, appealed, hadExistingExams = true))

        // New publish timestamp alone -> invalidates BOTH
        val republished = base.copy(publishedAtEpochMs = 2_000L)
        assertTrue(GezerExamRules.hasExamPdfInvalidatingChange(base, republished))
        assertTrue(GezerExamRules.hasExamGradeChanged(base, republished, hadExistingExams = true))

        // Scan button token changed (re-scan) -> invalidates PDF only, not histogram
        val rescanned = base.copy(scanInputName = "btn_2")
        assertTrue(GezerExamRules.hasExamPdfInvalidatingChange(base, rescanned))
        assertFalse(GezerExamRules.hasExamGradeChanged(base, rescanned, hadExistingExams = true))
    }

    @Test
    fun `computeSemesterSummary calculates weighted average from BGU4U credits and handles partial matches`() {
        val sem = "שנה\"ל תשפ''ו סמסטר ב'"
        val c1 = sampleExam(
            id = "w1",
            semesterTitle = sem,
            courseNumber = "20212011",
            moed = "א'",
            gradeStatus = ExamGradeStatus.GRADED,
            finalGradeValue = 90.0,
        )
        val c2 = sampleExam(
            id = "w2",
            semesterTitle = sem,
            courseNumber = "20213011",
            moed = "א'",
            gradeStatus = ExamGradeStatus.GRADED,
            finalGradeValue = 80.0,
        )
        val c3 = sampleExam(
            id = "w3",
            semesterTitle = sem,
            courseNumber = "20214011",
            moed = "א'",
            gradeStatus = ExamGradeStatus.GRADED,
            finalGradeValue = 100.0,
        )

        // Full BGU4U credit match including a 0-credit workshop
        val full = GezerExamRules.computeSemesterSummary(
            semesterTitle = sem,
            semesterExams = listOf(c1, c2, c3),
            creditsByCourseKey = mapOf(
                "$sem|20212011" to 5.0,
                "$sem|20213011" to 2.5,
                "$sem|20214011" to 0.0,
            ),
        )
        assertTrue(full.isWeighted)
        assertFalse(full.isPartiallyWeighted)
        // (90*5 + 80*2.5) / 7.5 = 86.666...
        assertEquals(86.666, full.weightedAverage!!, 0.01)
        assertEquals(7.5, full.weightedCredits, 0.001)
        assertEquals(90.0, full.unweightedAverage!!, 0.001)
        assertEquals(
            "3 קורסים עם ציון · 7.5 נק\"ז · ממוצע משוקלל",
            GezerExamRules.formatSummarySubtitleHe(full),
        )

        // Partial credit match (only 2 of 3 courses have BGU4U credits)
        val partial = GezerExamRules.computeSemesterSummary(
            semesterTitle = sem,
            semesterExams = listOf(c1, c2, c3),
            creditsByCourseKey = mapOf(
                "$sem|20212011" to 4.0,
                "$sem|20213011" to 2.0,
            ),
        )
        assertTrue(partial.isWeighted)
        assertTrue(partial.isPartiallyWeighted)
        assertEquals(2, partial.creditsMatchedCourseCount)
        assertEquals(86.666, partial.weightedAverage!!, 0.01)
        assertEquals(
            "3 קורסים · ממוצע משוקלל (2/3 עם נק\"ז · 6 נק\"ז)",
            GezerExamRules.formatSummarySubtitleHe(partial),
        )
    }

    @Test
    fun `formatSemesterTitle and formatShortSemesterChip honor Hebrew and Gregorian year formats`() {
        val raw = "שנה\"ל תשפ''ו סמסטר ב'"
        assertEquals(raw, GezerExamRules.formatSemesterTitle(raw, AcademicYearFormat.HEBREW))
        assertEquals("שנה\"ל 2026 סמסטר ב'", GezerExamRules.formatSemesterTitle(raw, AcademicYearFormat.GREGORIAN))

        assertEquals("תשפ''ו ב'", GezerExamRules.formatShortSemesterChip(raw, AcademicYearFormat.HEBREW))
        assertEquals("2026 ב'", GezerExamRules.formatShortSemesterChip(raw, AcademicYearFormat.GREGORIAN))

        assertEquals("כל הסמסטרים", GezerExamRules.formatSemesterTitle("כל הסמסטרים", AcademicYearFormat.GREGORIAN))
    }
}
