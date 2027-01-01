package com.betterbgu.app.core.exams

import com.betterbgu.app.core.calendar.IcsCalendarBuilder
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.network.mobitti.MobittiConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MobittiExamMatchRulesTest {

    private val examDay1 = LocalDate.of(2027, 2, 5).toEpochDay()
    private val examDay2 = LocalDate.of(2027, 2, 18).toEpochDay()
    private val today = LocalDate.of(2027, 1, 15).toEpochDay()

    @Test
    fun mergeUpcomingExams_reconcilesByDateMoedAndTitleAndKeepsStandaloneMobitti() {
        val gezer = listOf(
            sampleGezerExam(id = "g1", courseName = "מערכות הפעלה", moed = "א'", epochDay = examDay1),
        )
        val mobitti = listOf(
            sampleMobittiExam(
                id = "m1",
                courseName = "מערכות הפעלה",
                term = "א'",
                epochDay = examDay1,
                startTime = "09:00",
                endTime = null,
                building = "בנין 34",
                room = "חדר 201",
                campus = "מרכז",
            ),
            sampleMobittiExam(
                id = "m2",
                courseName = "למידת מכונה",
                term = "א'",
                epochDay = examDay2,
                startTime = "13:30",
                endTime = null,
                building = null,
                room = null,
                roomRaw = MobittiConstants.UNASSIGNED_ROOM_MARKER,
                campus = null,
            ),
        )

        val merged = MobittiExamMatchRules.mergeUpcomingExams(
            gezerUpcoming = gezer,
            mobittiExams = mobitti,
            todayEpochDay = today,
        )

        assertEquals(2, merged.size)

        val first = merged[0]
        assertFalse(first.isMobittiOnly)
        assertEquals("g1", first.exam.id)
        assertEquals("09:00", first.scheduleDetails?.startTime)
        assertEquals("בנין 34 · חדר 201 · מרכז", MobittiExamMatchRules.formatLocationDisplay(first.scheduleDetails))

        val second = merged[1]
        assertTrue(second.isMobittiOnly)
        assertEquals("למידת מכונה", second.exam.courseName)
        assertEquals("13:30", second.scheduleDetails?.startTime)
        assertTrue(second.scheduleDetails?.isExplicitlyUnassigned == true)
        assertNull(MobittiExamMatchRules.formatLocationDisplay(second.scheduleDetails))
    }

    @Test
    fun mergeUpcomingExams_usesSingleCandidateDateMoedFallbackWhenTitleDiffers() {
        val gezer = listOf(
            sampleGezerExam(id = "g1", courseName = "מבוא לאלגוריתמים (מורחב)", moed = "א'", epochDay = examDay1),
        )
        val mobitti = listOf(
            sampleMobittiExam(
                id = "m1",
                courseName = "אלגוריתמים א",
                term = "א'",
                epochDay = examDay1,
                startTime = "14:00",
                endTime = "17:00",
                building = "בנין 37",
                room = "חדר 102",
                campus = null,
            ),
        )

        val merged = MobittiExamMatchRules.mergeUpcomingExams(
            gezerUpcoming = gezer,
            mobittiExams = mobitti,
            todayEpochDay = today,
        )

        assertEquals(1, merged.size)
        assertEquals("14:00–17:00", MobittiExamMatchRules.formatTimeRange(merged.single().scheduleDetails))
        assertEquals("בנין 37 · חדר 102", MobittiExamMatchRules.formatLocationDisplay(merged.single().scheduleDetails))
    }

    @Test
    fun calendarExport_emitsTimedIcsWithThreeHourDefaultAndLocation() {
        val exam = sampleGezerExam(id = "g1", courseName = "מערכות הפעלה", moed = "א'", epochDay = examDay1)
        val details = ExamScheduleDetails(
            startTime = "09:00",
            endTime = null,
            building = "בנין 34",
            room = "חדר 201",
            campus = "מרכז",
            roomRaw = "חדר 201",
            lastUpdatedText = "",
        )

        val spec = IcsCalendarBuilder.buildExamEventSpec(exam, details)
        assertNotNull(spec)
        assertTrue(spec!!.isTimed)
        assertEquals(3L * 60L * 60L * 1000L, spec.endTimeEpochMs!! - spec.startTimeEpochMs!!)
        assertEquals("בנין 34, חדר 201, מרכז", spec.location)

        val ics = IcsCalendarBuilder.buildScheduledExamsIcsContent(listOf(exam to details))
        assertTrue(ics.contains("DTSTART:20270205T070000Z")) // 09:00 Asia/Jerusalem (UTC+2 in Feb)
        assertTrue(ics.contains("DTEND:20270205T100000Z")) // 12:00 Asia/Jerusalem
        assertTrue(ics.contains("LOCATION:בנין 34\\, חדר 201\\, מרכז"))
        assertTrue(ics.contains("TRIGGER:-PT2H"))

        // Without Mobitti details, falls back cleanly to all-day event
        val fallbackIcs = IcsCalendarBuilder.buildScheduledExamsIcsContent(listOf(exam to null))
        assertTrue(fallbackIcs.contains("DTSTART;VALUE=DATE:20270205"))
        assertFalse(fallbackIcs.contains("LOCATION:"))
    }

    private fun sampleGezerExam(
        id: String,
        courseName: String,
        moed: String,
        epochDay: Long,
    ): ExamRecordEntity = ExamRecordEntity(
        id = id,
        semesterOrder = 0,
        semesterTitle = "תשפ\"ז א'",
        courseNumber = "20212081",
        courseName = courseName,
        groupNumber = "1",
        examPeriod = "תום סמסטר",
        moed = moed,
        examDateText = "05.02.2027",
        examDateEpochDay = epochDay,
        notebookStatus = ExamNotebookStatus.UPCOMING,
        notebookStatusText = "",
        scanInputName = null,
        scanInputValue = null,
        examGradeText = null,
        examGradeValue = null,
        finalGradeText = null,
        finalGradeValue = null,
        gradeStatus = ExamGradeStatus.PENDING,
        gradeStatusText = "",
        publishedAtText = "",
        publishedAtEpochMs = 0L,
        localPdfPath = null,
        rowOrder = 0,
        lastSyncedAt = 1000L,
    )

    private fun sampleMobittiExam(
        id: String,
        courseName: String,
        term: String,
        epochDay: Long,
        startTime: String?,
        endTime: String?,
        building: String?,
        room: String?,
        campus: String?,
        roomRaw: String = room.orEmpty(),
    ): MobittiExamEntity = MobittiExamEntity(
        id = id,
        externalId = id,
        courseName = courseName,
        term = term,
        examType = "1",
        dateText = "05/02/2027",
        examDateEpochDay = epochDay,
        startTime = startTime,
        endTime = endTime,
        room = room,
        roomRaw = roomRaw,
        building = building,
        campus = campus,
        lastUpdatedText = "",
        registeredToExam = true,
        lastSyncedAt = 1000L,
    )
}
