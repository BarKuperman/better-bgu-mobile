package com.betterbgu.app.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameSanitizerTest {

    @Test
    fun `preserves Hebrew and English titles cleanly`() {
        val input = "הרצאה 12 - מבוא לתקשורת נתונים (TCP & UDP)"
        val sanitized = FilenameSanitizer.sanitize(input)
        assertEquals("הרצאה 12 - מבוא לתקשורת נתונים (TCP & UDP)", sanitized)
    }

    @Test
    fun `strips illegal Android FAT and Windows filename characters`() {
        val input = """הרצאה 1: מבוא/סקירה*?"<>|\ 2025"""
        val sanitized = FilenameSanitizer.sanitize(input)
        assertEquals("הרצאה 1 מבוא סקירה 2025", sanitized)
        val illegal = listOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')
        for (ch in illegal) {
            assertFalse("Should not contain $ch", sanitized.contains(ch))
        }
    }

    @Test
    fun `handles trailing dots, whitespace, reserved names, and empty input`() {
        assertEquals("Lecture 3", FilenameSanitizer.sanitize("  ...Lecture   3...  "))
        assertEquals("CON_", FilenameSanitizer.sanitize("CON"))
        assertEquals("video", FilenameSanitizer.sanitize("   ///:::**   "))
    }

    @Test
    fun `respects maximum length limit`() {
        val longName = "א".repeat(200)
        val sanitized = FilenameSanitizer.sanitize(longName, maxLength = 80)
        assertTrue(sanitized.length <= 80)
        assertEquals(80, sanitized.length)
    }
}
