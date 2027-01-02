package com.betterbgu.app.core.exams

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CourseExamMatchRulesTest {

    private fun sampleCourse(
        id: Long = 68800L,
        fullname: String = "202.1.2081 - מערכות הפעלה (Operating Systems)",
        shortname: String = "OS-2027A",
        courseCategory: String = "Computer Science",
        isInProgress: Boolean = true,
        startDate: Long = 0L,
        endDate: Long = 0L,
    ) = CourseEntity(
        id = id,
        fullname = fullname,
        shortname = shortname,
        courseCategory = courseCategory,
        viewUrl = "https://moodle.bgu.ac.il/moodle/course/view.php?id=$id",
        courseImage = null,
        isFavourite = true,
        isInProgress = isInProgress,
        startDate = startDate,
        endDate = endDate,
    )

    private fun sampleExam(
        id: String = "e1",
        semesterOrder: Int = 0,
        semesterTitle: String = "שנה\"ל תשפ''ז סמסטר א'",
        courseNumber: String = "20212081",
        courseName: String = "מערכות הפעלה",
        moed: String = "א'",
        examDateText: String = "05.02.2027",
        examDateEpochDay: Long? = LocalDate.of(2027, 2, 5).toEpochDay(),
        notebookStatus: String = ExamNotebookStatus.UPCOMING,
        gradeStatus: String = ExamGradeStatus.PENDING,
        examGradeValue: Double? = null,
        finalGradeValue: Double? = null,
    ) = ExamRecordEntity(
        id = id,
        semesterOrder = semesterOrder,
        semesterTitle = semesterTitle,
        courseNumber = courseNumber,
        courseName = courseName,
        groupNumber = "1",
        examPeriod = "תום סמסטר",
        moed = moed,
        examDateText = examDateText,
        examDateEpochDay = examDateEpochDay,
        notebookStatus = notebookStatus,
        notebookStatusText = "",
        scanInputName = if (notebookStatus == ExamNotebookStatus.AVAILABLE) "exTOKEN==" else null,
        scanInputValue = if (notebookStatus == ExamNotebookStatus.AVAILABLE) "קובץ המחברת" else null,
        examGradeText = examGradeValue?.toInt()?.toString(),
        examGradeValue = examGradeValue,
        finalGradeText = finalGradeValue?.toInt()?.toString(),
        finalGradeValue = finalGradeValue,
        gradeStatus = gradeStatus,
        gradeStatusText = "",
        publishedAtText = "",
        publishedAtEpochMs = 0L,
        localPdfPath = null,
        rowOrder = 0,
        lastSyncedAt = 1_000L,
    )

    private fun sampleMobittiExam(
        id: String = "m1",
        courseName: String = "מערכות הפעלה",
        term: String = "א'",
        dateText: String = "05.02.2027",
        examDateEpochDay: Long? = LocalDate.of(2027, 2, 5).toEpochDay(),
        startTime: String? = "09:00",
        endTime: String? = "12:00",
        building: String? = "בניין 34",
        room: String? = "חדר 201",
        campus: String? = "מרכז",
    ) = MobittiExamEntity(
        id = id,
        externalId = id,
        courseName = courseName,
        term = term,
        examType = "1",
        dateText = dateText,
        examDateEpochDay = examDateEpochDay,
        startTime = startTime,
        endTime = endTime,
        room = room,
        roomRaw = "$building $room",
        building = building,
        campus = campus,
        lastUpdatedText = "01/02/2027 10:15",
        registeredToExam = true,
        lastSyncedAt = 1_000L,
    )

    private fun sampleBgu4uCourse(
        courseCode: String = "202.1.2081",
        year: Int = 2027,
        semester: Int = 1,
        numericGrade: Int? = 92,
        gradeStatus: Bgu4uGradeStatus = Bgu4uGradeStatus.GRADED,
    ) = Bgu4uCourseRecordEntity(
        id = "${year}_${semester}_$courseCode",
        degreeCode = "202",
        year = year,
        semester = semester,
        rowOrder = 0,
        courseCode = courseCode,
        courseNumber8 = courseCode.filter(Char::isDigit),
        groupNumber = "1",
        titleHe = "מערכות הפעלה",
        titleEn = "Operating Systems",
        lecturerHe = null,
        lecturerEn = "Prof. Cohen",
        courseType = "חובה",
        gradeRaw = numericGrade?.toString().orEmpty(),
        numericGrade = numericGrade,
        gradeStatus = gradeStatus.name,
        credits = 4.0,
        hours = 4.0,
        moedGradesJson = "[]",
        lastSyncedAt = 1_000L,
    )

    @Test
    fun `extractCourseNumber8 handles dotted, dashed, and plain 8-digit codes`() {
        assertEquals(
            "20212081",
            CourseExamMatchRules.extractCourseNumber8(
                sampleCourse(shortname = "2026-1-202.1.2081", fullname = "Operating Systems"),
            ),
        )
        assertEquals(
            "20212081",
            CourseExamMatchRules.extractCourseNumber8(
                sampleCourse(shortname = "202-1-2081", fullname = "Operating Systems"),
            ),
        )
        assertEquals(
            "20212081",
            CourseExamMatchRules.extractCourseNumber8(
                sampleCourse(shortname = "OS-2027A", fullname = "20212081 מערכות הפעלה"),
            ),
        )
        assertNull(
            CourseExamMatchRules.extractCourseNumber8(
                sampleCourse(shortname = "OS-2027A", fullname = "מערכות הפעלה"),
            ),
        )
    }

    @Test
    fun `matchCourseExams attaches Mobitti time and room to upcoming Gezer exam`() {
        val today = LocalDate.of(2027, 1, 2).toEpochDay()
        val course = sampleCourse()
        val gezerUpcoming = sampleExam(id = "os_a", moed = "א'", examDateEpochDay = LocalDate.of(2027, 2, 5).toEpochDay())
        val otherCourseExam = sampleExam(id = "algo_a", courseNumber = "20212041", courseName = "אלגוריתמים")
        val mobitti = sampleMobittiExam(id = "m_os_a")

        val result = CourseExamMatchRules.matchCourseExams(
            course = course,
            allGezerExams = listOf(gezerUpcoming, otherCourseExam),
            allMobittiExams = listOf(mobitti),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )

        assertEquals(1, result.upcomingExams.size)
        assertEquals("os_a", result.upcomingExams.single().exam.id)
        assertEquals("09:00", result.upcomingExams.single().scheduleDetails?.startTime)
        assertEquals("חדר 201", result.upcomingExams.single().scheduleDetails?.room)
        assertTrue(result.pastOrGradedSittings.isEmpty())
    }

    @Test
    fun `matchCourseExams scopes retaken course across semesters using Moodle term`() {
        val today = LocalDate.of(2027, 1, 2).toEpochDay()
        val oldCourse = sampleCourse(
            id = 50001L,
            fullname = "202.1.2081 - מערכות הפעלה",
            shortname = "2026-1-202.1.2081",
            isInProgress = false,
        )
        val newCourse = sampleCourse(
            id = 68800L,
            fullname = "202.1.2081 - מערכות הפעלה",
            shortname = "2027-1-202.1.2081",
            isInProgress = true,
        )

        val oldExam = sampleExam(
            id = "old_sem",
            semesterOrder = 2,
            semesterTitle = "שנה\"ל תשפ''ו סמסטר א'",
            examDateText = "01.02.2026",
            examDateEpochDay = LocalDate.of(2026, 2, 1).toEpochDay(),
            notebookStatus = ExamNotebookStatus.AVAILABLE,
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 52.0,
            finalGradeValue = 52.0,
        )
        val newExam = sampleExam(
            id = "new_sem",
            semesterOrder = 0,
            semesterTitle = "שנה\"ל תשפ''ז סמסטר א'",
            examDateText = "05.02.2027",
            examDateEpochDay = LocalDate.of(2027, 2, 5).toEpochDay(),
            notebookStatus = ExamNotebookStatus.UPCOMING,
            gradeStatus = ExamGradeStatus.PENDING,
        )

        val oldMatch = CourseExamMatchRules.matchCourseExams(
            course = oldCourse,
            allGezerExams = listOf(oldExam, newExam),
            allMobittiExams = emptyList(),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )
        assertTrue(oldMatch.upcomingExams.isEmpty())
        assertEquals(listOf("old_sem"), oldMatch.pastOrGradedSittings.map { it.id })
        assertEquals("52", oldMatch.headlineGradeText)
        assertEquals(2026, oldMatch.distributionTarget?.year)
        assertEquals(1, oldMatch.distributionTarget?.semester)

        val newMatch = CourseExamMatchRules.matchCourseExams(
            course = newCourse,
            allGezerExams = listOf(oldExam, newExam),
            allMobittiExams = emptyList(),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )
        assertEquals(listOf("new_sem"), newMatch.upcomingExams.map { it.exam.id })
        assertTrue(newMatch.pastOrGradedSittings.isEmpty())
        assertNull(newMatch.headlineGradeText)
    }

    @Test
    fun `matchCourseExams hides unattempted Moed B by default and reveals when showAllSittings is true`() {
        val today = LocalDate.of(2027, 3, 1).toEpochDay()
        val course = sampleCourse()
        val moedA = sampleExam(
            id = "moed_a",
            moed = "א'",
            examDateEpochDay = LocalDate.of(2027, 2, 5).toEpochDay(),
            notebookStatus = ExamNotebookStatus.AVAILABLE,
            gradeStatus = ExamGradeStatus.GRADED,
            examGradeValue = 91.0,
            finalGradeValue = 94.0,
        )
        val moedB = sampleExam(
            id = "moed_b",
            moed = "ב'",
            examDateText = "28.02.2027",
            examDateEpochDay = LocalDate.of(2027, 2, 28).toEpochDay(),
            notebookStatus = ExamNotebookStatus.NONE,
            gradeStatus = ExamGradeStatus.NOT_REPORTED,
        )

        val defaultMatch = CourseExamMatchRules.matchCourseExams(
            course = course,
            allGezerExams = listOf(moedA, moedB),
            allMobittiExams = emptyList(),
            allBgu4uCourses = emptyList(),
            showAllSittings = false,
            todayEpochDay = today,
        )
        assertEquals(listOf("moed_a"), defaultMatch.pastOrGradedSittings.map { it.id })
        assertTrue(defaultMatch.hasHiddenUnattemptedSittings)
        assertEquals("94", defaultMatch.headlineGradeText)
        assertNotNull(defaultMatch.distributionTarget)

        val allMatch = CourseExamMatchRules.matchCourseExams(
            course = course,
            allGezerExams = listOf(moedA, moedB),
            allMobittiExams = emptyList(),
            allBgu4uCourses = emptyList(),
            showAllSittings = true,
            todayEpochDay = today,
        )
        assertEquals(listOf("moed_a", "moed_b"), allMatch.pastOrGradedSittings.map { it.id })
    }

    @Test
    fun `matchCourseExams supports Mobitti-only upcoming exam before Gezer ID is connected without numeric title collision`() {
        val today = LocalDate.of(2027, 1, 2).toEpochDay()
        val osCourse = sampleCourse(fullname = "202.1.2081 - מערכות הפעלה (Operating Systems)")
        val linAlg1 = sampleCourse(id = 101L, fullname = "201.1.1011 - אלגברה לינארית 1")
        val linAlg2 = sampleCourse(id = 102L, fullname = "201.1.1021 - אלגברה לינארית 2")

        val mobittiOs = sampleMobittiExam(id = "m_os", courseName = "מערכות הפעלה")
        val mobittiLinAlg1 = sampleMobittiExam(id = "m_la1", courseName = "אלגברה לינארית 1")

        val osMatch = CourseExamMatchRules.matchCourseExams(
            course = osCourse,
            allGezerExams = emptyList(),
            allMobittiExams = listOf(mobittiOs, mobittiLinAlg1),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )
        assertEquals(listOf("m_os"), osMatch.upcomingExams.map { it.exam.id })
        assertTrue(osMatch.upcomingExams.single().isMobittiOnly)

        val la1Match = CourseExamMatchRules.matchCourseExams(
            course = linAlg1,
            allGezerExams = emptyList(),
            allMobittiExams = listOf(mobittiOs, mobittiLinAlg1),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )
        assertEquals(listOf("m_la1"), la1Match.upcomingExams.map { it.exam.id })

        val la2Match = CourseExamMatchRules.matchCourseExams(
            course = linAlg2,
            allGezerExams = emptyList(),
            allMobittiExams = listOf(mobittiOs, mobittiLinAlg1),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )
        assertTrue(la2Match.upcomingExams.isEmpty())
    }

    @Test
    fun `matchCourseExams falls back to BGU4U grade and distribution when Gezer has no rows`() {
        val today = LocalDate.of(2027, 1, 2).toEpochDay()
        val course = sampleCourse()
        val bgu4u = sampleBgu4uCourse(courseCode = "202.1.2081", year = 2026, semester = 2, numericGrade = 92)

        val result = CourseExamMatchRules.matchCourseExams(
            course = course,
            allGezerExams = emptyList(),
            allMobittiExams = emptyList(),
            allBgu4uCourses = listOf(bgu4u),
            todayEpochDay = today,
        )

        assertTrue(result.hasAnyExamData)
        assertEquals("92", result.headlineGradeText)
        assertTrue(result.isHeadlineFromBgu4u)
        assertNotNull(result.distributionTarget)
        assertEquals("202.1.2081", result.distributionTarget?.courseCode)
        assertEquals(2026, result.distributionTarget?.year)
        assertEquals(2, result.distributionTarget?.semester)
        assertFalse(result.hasHiddenUnattemptedSittings)
    }

    @Test
    fun `matchCourseExams matches concatenated shortnames, spaced codes, and department-renumbered titles`() {
        val today = LocalDate.of(2027, 1, 2).toEpochDay()
        val gezerExam = sampleExam(
            id = "e_concat",
            courseNumber = "20212011",
            courseName = "מודלים חישוביים",
        )
        val renumberedExam = sampleExam(
            id = "e_renum",
            courseNumber = "23213051",
            courseName = "ניתוח ועיצוב מערכות תוכנה",
        )

        // Concatenated year+semester+8-digit shortname (no delimiters around course code)
        val concatCourse = sampleCourse(
            fullname = "מודלים חישוביים (202.1.2011)",
            shortname = "2027120212011",
        )
        val concatMatch = CourseExamMatchRules.matchCourseExams(
            course = concatCourse,
            allGezerExams = listOf(gezerExam),
            allMobittiExams = emptyList(),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )
        assertEquals(listOf("e_concat"), concatMatch.upcomingExams.map { it.exam.id })

        // Department-renumbered course: Moodle has 202.1.3051 while Gezer has 23213051
        val renumberedCourse = sampleCourse(
            fullname = "202.1.3051 - ניתוח ועיצוב מערכות תוכנה - תשפ\"ז סמסטר א'",
            shortname = "202.1.3051",
        )
        val renumberedMatch = CourseExamMatchRules.matchCourseExams(
            course = renumberedCourse,
            allGezerExams = listOf(renumberedExam),
            allMobittiExams = emptyList(),
            allBgu4uCourses = emptyList(),
            todayEpochDay = today,
        )
        assertEquals(listOf("e_renum"), renumberedMatch.upcomingExams.map { it.exam.id })
        assertEquals("23213051", renumberedMatch.courseNumber8)
    }
}
