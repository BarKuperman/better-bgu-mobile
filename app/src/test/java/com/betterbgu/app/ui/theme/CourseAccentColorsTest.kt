package com.betterbgu.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CourseAccentColorsTest {

    @Test
    fun normalizesValidHexAndRejectsInvalid() {
        assertEquals("#3F51B5", CourseAccentColors.normalizeHexOrNull("3f51b5"))
        assertEquals("#3F51B5", CourseAccentColors.normalizeHexOrNull("  #3F51b5 "))
        assertNull(CourseAccentColors.normalizeHexOrNull(""))
        assertNull(CourseAccentColors.normalizeHexOrNull("#FFF"))
        assertNull(CourseAccentColors.normalizeHexOrNull("#ZZZZZZ"))
    }

    @Test
    fun roundTripsArgbThroughHsvAccurately() {
        for ((hex, _) in CourseAccentColors.PRESET_PALETTE) {
            val argb = CourseAccentColors.parseArgbOrNull(hex)
            assertNotNull(argb)
            val (h, s, v) = CourseAccentColors.argbToHsv(argb!!)
            val restored = CourseAccentColors.hsvToArgb(h, s, v)
            assertEquals(hex, CourseAccentColors.formatHex(restored))
        }
    }
}
