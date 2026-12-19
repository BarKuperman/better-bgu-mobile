package com.betterbgu.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CourseIconsTest {

    @Test
    fun resolvesExplicitIconKeyCaseInsensitivelyAndFallsBackToAutoSubject() {
        assertEquals(CourseIconOption.TERMINAL, CourseIconRules.resolve("terminal", "Calculus 1"))
        assertEquals(CourseIconOption.PSYCHOLOGY, CourseIconRules.resolve("  PSYCHOLOGY ", "General"))
        assertEquals(CourseIconOption.FUNCTIONS, CourseIconRules.resolve(null, "חדו״א 2"))
        assertEquals(CourseIconOption.HUB, CourseIconRules.resolve("unknown_key", "מבני נתונים"))
        assertEquals(CourseIconOption.LAYERS, CourseIconRules.resolve("", "Philosophy"))
        assertNull(CourseIconRules.fromKeyOrNull("does_not_exist"))
    }

    @Test
    fun allCourseIconOptionsHaveUniqueKeysAndNonBlankLabels() {
        val keys = CourseIconOption.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        for (option in CourseIconOption.entries) {
            assertEquals(option, CourseIconRules.fromKeyOrNull(option.key))
            assert(option.label.isNotBlank())
        }
    }

    @Test
    fun parseCourseStaffSplitsTrimsAndDeduplicates() {
        assertEquals(
            listOf("סדצקי מרינה", "ד״ר יוסי כהן", "Prof. Jane Doe"),
            CourseIconRules.parseCourseStaff("סדצקי מרינה, ד״ר יוסי כהן; Prof. Jane Doe, סדצקי מרינה"),
        )
        assertEquals(emptyList<String>(), CourseIconRules.parseCourseStaff("   "))
        assertEquals(emptyList<String>(), CourseIconRules.parseCourseStaff(null))
    }
}
