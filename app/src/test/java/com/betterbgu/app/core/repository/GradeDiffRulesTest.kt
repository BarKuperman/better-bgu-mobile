package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseGradeItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeDiffRulesTest {

    private fun gradeItem(
        id: String = "68513_100",
        gradeItemId: Long = 100L,
        courseId: Long = 68513L,
        courseName: String = "Systems Programming",
        itemName: String = "HW 1",
        itemType: String = "mod",
        gradeRaw: Double? = null,
        gradeFormatted: String = "-",
        percentageFormatted: String = "-",
        feedbackHtml: String = "",
        isHidden: Boolean = false,
    ): CourseGradeItemEntity = CourseGradeItemEntity(
        id = id,
        gradeItemId = gradeItemId,
        courseId = courseId,
        courseName = courseName,
        itemName = itemName,
        itemType = itemType,
        itemModule = "assign",
        cmId = 10L,
        categoryId = 1L,
        categoryName = "Assignments",
        sortOrder = 1,
        gradeRaw = gradeRaw,
        gradeFormatted = gradeFormatted,
        gradeMin = 0.0,
        gradeMax = 100.0,
        rangeFormatted = "0–100",
        percentageFormatted = percentageFormatted,
        letterGradeFormatted = "",
        weightFormatted = "10%",
        averageFormatted = "",
        feedbackHtml = feedbackHtml,
        isHidden = isHidden,
        isLocked = false,
        lastSyncedAt = 1_000L,
    )

    @Test
    fun initialSeedEmitsZeroNotifications() {
        val fetched = listOf(
            gradeItem(id = "68513_1", gradeItemId = 1L, itemName = "HW 1", gradeRaw = 95.0, gradeFormatted = "95.00"),
            gradeItem(id = "68513_2", gradeItemId = 2L, itemName = "HW 2", gradeRaw = 88.0, gradeFormatted = "88.00", feedbackHtml = "<p>Nice!</p>"),
        )
        val events = GradeDiffRules.diffCourseGrades(
            existing = emptyList(),
            fetched = fetched,
            hasSyncedGradesBefore = false,
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun detectsNewGradeOnPreviouslyUngradedAndNewItems() {
        val existing = listOf(
            gradeItem(id = "68513_1", gradeItemId = 1L, itemName = "HW 1", gradeRaw = null, gradeFormatted = "-"),
            gradeItem(id = "68513_2", gradeItemId = 2L, itemName = "HW 2", gradeRaw = 90.0, gradeFormatted = "90.00"),
        )
        val fetched = listOf(
            gradeItem(
                id = "68513_1",
                gradeItemId = 1L,
                itemName = "HW 1",
                gradeRaw = 96.0,
                gradeFormatted = "96.00",
                percentageFormatted = "96%",
                feedbackHtml = "<p>Clean solution</p>",
            ),
            gradeItem(id = "68513_2", gradeItemId = 2L, itemName = "HW 2", gradeRaw = 90.0, gradeFormatted = "90"),
            gradeItem(id = "68513_3", gradeItemId = 3L, itemName = "Quiz 1", gradeRaw = 100.0, gradeFormatted = "100.00"),
        )

        val events = GradeDiffRules.diffCourseGrades(
            existing = existing,
            fetched = fetched,
            hasSyncedGradesBefore = true,
        )

        assertEquals(2, events.size)
        assertEquals(GradeNotificationKind.NEW_GRADE, events[0].kind)
        assertEquals("HW 1", events[0].itemName)
        assertEquals("96.00", events[0].newGradeText)
        assertEquals("96%", events[0].percentageText)
        assertEquals("Clean solution", events[0].feedbackPreview)
        assertEquals("HW 1: 96.00 (96%)", GradeDiffRules.formatEventSummaryLine(events[0]))

        assertEquals(GradeNotificationKind.NEW_GRADE, events[1].kind)
        assertEquals("Quiz 1", events[1].itemName)
    }

    @Test
    fun detectsGradeUpdatedAndNewFeedbackWithoutFalsePositives() {
        val existing = listOf(
            gradeItem(id = "68513_1", gradeItemId = 1L, itemName = "HW 1", gradeRaw = 85.0, gradeFormatted = "85.00"),
            gradeItem(id = "68513_2", gradeItemId = 2L, itemName = "HW 2", gradeRaw = 78.0, gradeFormatted = "78.00", feedbackHtml = ""),
            gradeItem(id = "68513_3", gradeItemId = 3L, itemName = "HW 3", gradeRaw = 92.0, gradeFormatted = "92.00", feedbackHtml = "<p>Already seen</p>"),
            gradeItem(id = "68513_4", gradeItemId = 4L, itemName = "Pass/Fail", gradeRaw = null, gradeFormatted = "Pass"),
        )
        val fetched = listOf(
            gradeItem(id = "68513_1", gradeItemId = 1L, itemName = "HW 1", gradeRaw = 91.5, gradeFormatted = "91.50"),
            gradeItem(id = "68513_2", gradeItemId = 2L, itemName = "HW 2", gradeRaw = 78.0, gradeFormatted = "78.00", feedbackHtml = "<p>Regraded part B</p>"),
            gradeItem(id = "68513_3", gradeItemId = 3L, itemName = "HW 3", gradeRaw = 92.0, gradeFormatted = "92", feedbackHtml = "<p>Already seen</p>"),
            gradeItem(id = "68513_4", gradeItemId = 4L, itemName = "Pass/Fail", gradeRaw = null, gradeFormatted = "Distinction"),
        )

        val events = GradeDiffRules.diffCourseGrades(
            existing = existing,
            fetched = fetched,
            hasSyncedGradesBefore = true,
        )

        assertEquals(3, events.size)

        assertEquals(GradeNotificationKind.GRADE_UPDATED, events[0].kind)
        assertEquals("HW 1 updated: 85.00 → 91.50", GradeDiffRules.formatEventSummaryLine(events[0]))

        assertEquals(GradeNotificationKind.NEW_FEEDBACK, events[1].kind)
        assertEquals("Feedback on HW 2: Regraded part B", GradeDiffRules.formatEventSummaryLine(events[1]))

        assertEquals(GradeNotificationKind.GRADE_UPDATED, events[2].kind)
        assertEquals("Pass/Fail updated: Pass → Distinction", GradeDiffRules.formatEventSummaryLine(events[2]))
    }

    @Test
    fun ignoresHiddenCourseAndCategoryRows() {
        val existing = listOf(
            gradeItem(id = "68513_course", gradeItemId = 1L, itemName = "Course total", itemType = "course", gradeRaw = 80.0, gradeFormatted = "80.00"),
            gradeItem(id = "68513_cat", gradeItemId = 2L, itemName = "Homework", itemType = "category", gradeRaw = 80.0, gradeFormatted = "80.00"),
        )
        val fetched = listOf(
            gradeItem(id = "68513_course", gradeItemId = 1L, itemName = "Course total", itemType = "course", gradeRaw = 90.0, gradeFormatted = "90.00"),
            gradeItem(id = "68513_cat", gradeItemId = 2L, itemName = "Homework", itemType = "category", gradeRaw = 90.0, gradeFormatted = "90.00"),
            gradeItem(id = "68513_hidden", gradeItemId = 3L, itemName = "Hidden Exam", itemType = "mod", gradeRaw = 100.0, gradeFormatted = "100.00", isHidden = true),
        )

        val events = GradeDiffRules.diffCourseGrades(
            existing = existing,
            fetched = fetched,
            hasSyncedGradesBefore = true,
        )
        assertTrue(events.isEmpty())
    }
}
