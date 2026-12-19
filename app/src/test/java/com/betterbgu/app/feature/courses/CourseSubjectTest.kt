package com.betterbgu.app.feature.courses

import org.junit.Assert.assertEquals
import org.junit.Test

class CourseSubjectTest {
    @Test
    fun recognizesMixedTitlesAndCourseNumbers() {
        assertEquals(CourseSubject.STRUCTURES, CourseSubject.fromTitle("מבני נתונים (202.1.1031)"))
        assertEquals(CourseSubject.MATH, CourseSubject.fromTitle("חדו״א 2"))
        assertEquals(CourseSubject.PROGRAMMING, CourseSubject.fromTitle("SYSTEMS PROGRAMMING - 2026"))
        assertEquals(CourseSubject.DATABASES, CourseSubject.fromTitle("Database Systems"))
        assertEquals(CourseSubject.SCIENCE, CourseSubject.fromTitle("פיזיקה 1"))
    }

    @Test
    fun unknownTitlesAndPartialMatchesUseGenericIcon() {
        assertEquals(CourseSubject.GENERAL, CourseSubject.fromTitle("Metaphysics"))
        assertEquals(CourseSubject.GENERAL, CourseSubject.fromTitle(""))
    }
}
