package com.betterbgu.app.feature.settings

import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import com.betterbgu.app.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnouncementSelectionTest {
    @Test fun seedOnlyUntilUserSaves() {
        val courses = listOf(
            CourseEntity(1, "A", "", "", "", null, true, false),
            CourseEntity(2, "B", "", "", "", null, false, true),
        )
        val settings = AppSettings()
        assertEquals(setOf(1L), initialSelection(settings, courses))
        assertEquals(setOf(2L), initialSelection(settings.copy(
            announcementNotificationScope = AnnouncementNotificationScope.IN_PROGRESS,
        ), courses))
        assertEquals(emptySet<Long>(), initialSelection(settings.copy(selectedAnnouncementCourses = emptySet()), courses))
        assertEquals(setOf(2L), initialSelection(settings.copy(selectedAnnouncementCourses = setOf(2L)), courses))
    }
}
