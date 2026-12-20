package com.betterbgu.app.core.exams

import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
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
}
