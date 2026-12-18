package com.betterbgu.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseAccentColorsTest {
    @Test
    fun fallbackDependsOnCourseIdNotItsPosition() {
        val ids = listOf(105L, 106L, 107L, Long.MAX_VALUE)
        val before = ids.associateWith(CourseAccentColors::defaultHex)
        assertEquals(before, ids.reversed().associateWith(CourseAccentColors::defaultHex))
        assertNotEquals(before[105L], before[106L])
        before.values.forEach { assertNotNull(CourseAccentColors.parseArgbOrNull(it)) }
    }

    @Test
    fun allAppAccentPresetsRemainReadableOnLightDarkAndBlack() {
        assertEquals(
            com.betterbgu.app.core.settings.AppAccentColor.BGU_ORANGE,
            com.betterbgu.app.core.settings.AppSettings().accentColor,
        )
        assertEquals(
            com.betterbgu.app.core.settings.AppAccentColor.BGU_ORANGE,
            com.betterbgu.app.core.settings.AppAccentColor.fromStoredName(null),
        )
        assertEquals(
            com.betterbgu.app.core.settings.AppAccentColor.BGU_ORANGE,
            com.betterbgu.app.core.settings.AppAccentColor.fromStoredName("UNKNOWN"),
        )
        for (preset in com.betterbgu.app.core.settings.AppAccentColor.entries) {
            assertEquals(preset, com.betterbgu.app.core.settings.AppAccentColor.fromStoredName(preset.name))
            val light = betterBguLightColorScheme(preset)
            val dark = betterBguDarkColorScheme(preset)
            val oled = dark.toAmoledDark()
            for (scheme in listOf(light, dark, oled)) {
                assertReadable(scheme.onPrimary, scheme.primary)
                assertReadable(scheme.primary, scheme.surface)
                assertReadable(scheme.onPrimaryContainer, scheme.primaryContainer)
                assertReadable(scheme.onSecondary, scheme.secondary)
                assertReadable(scheme.onSecondaryContainer, scheme.secondaryContainer)
                assertReadable(scheme.tertiary, scheme.surface)
                assertReadable(scheme.onTertiary, scheme.tertiary)
                assertReadable(scheme.onTertiaryContainer, scheme.tertiaryContainer)
                assertReadable(scheme.onSurfaceVariant, scheme.surfaceContainerLow)
            }
        }
    }

    @Test
    fun customAccentsRemainReadableOnLightDarkAndBlack() {
        val colors = CourseAccentColors.PRESET_PALETTE.map { it.first } +
            listOf("#000000", "#FFFFFF", "#F6F7F9", "#131415", "#777777", "#FFFF00")
        for (scheme in listOf(BetterBguLightColorScheme, BetterBguDarkColorScheme, BetterBguDarkColorScheme.toAmoledDark())) {
            for (hex in colors) {
                val accent = resolveCourseAccent(requireNotNull(CourseAccentColors.toComposeColorOrNull(hex)), scheme.surface)
                assertReadable(accent.accent, scheme.surface)
                assertReadable(accent.onContainer, accent.container)
                assertReadable(accent.onAccent, accent.accent)
            }
            assertReadable(scheme.onPrimary, scheme.primary)
            assertReadable(scheme.primary, scheme.surface)
            assertReadable(scheme.onSurfaceVariant, scheme.surfaceContainerLow)
            assertReadable(scheme.tertiary, scheme.surface)
        }
    }

    @Test
    fun oledOverridesOnlySurfacesAndKeepsSelectedPrimary() {
        val custom = BetterBguDarkColorScheme.copy(primary = Color.Cyan)
        val oled = custom.toAmoledDark()
        assertEquals(Color.Black, oled.background)
        assertEquals(Color.Black, oled.surface)
        assertEquals(Color(0xFF131415), oled.surfaceContainerLow)
        assertEquals(custom.primary, oled.primary)
        assertNotEquals(Color.Black, custom.background)
    }

    private fun assertReadable(foreground: Color, background: Color) {
        val a = foreground.luminance()
        val b = background.luminance()
        val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("Contrast $ratio for $foreground on $background", ratio >= 4.5f)
    }

    @Test
    fun normalizesValidHexAndRejectsInvalid() {
        assertEquals("#3F51B5", CourseAccentColors.normalizeHexOrNull("3f51b5"))
        assertEquals("#3F51B5", CourseAccentColors.normalizeHexOrNull("  #3F51b5 "))
        assertNull(CourseAccentColors.normalizeHexOrNull(""))
        assertNull(CourseAccentColors.normalizeHexOrNull("#FFF"))
        assertNull(CourseAccentColors.normalizeHexOrNull("#ZZZZZZ"))
    }

    @Test
    fun detailGridPresetsHaveElevenColorsAndDetectCustomHexAccurately() {
        assertEquals(11, CourseAccentColors.DETAIL_GRID_PRESETS.size)
        val hexes = CourseAccentColors.DETAIL_GRID_PRESETS.map { it.first }
        assertEquals(hexes.size, hexes.toSet().size)
        assertTrue("#475569" !in hexes)
        for (hex in hexes) {
            assertNotNull(CourseAccentColors.parseArgbOrNull(hex))
            assertTrue(!CourseAccentColors.isCustomGridColor(hex))
            assertTrue(!CourseAccentColors.isCustomGridColor(hex.lowercase()))
        }
        assertTrue(!CourseAccentColors.isCustomGridColor(null))
        assertTrue(!CourseAccentColors.isCustomGridColor(""))
        assertTrue(!CourseAccentColors.isCustomGridColor("#ZZZ"))
        assertTrue(CourseAccentColors.isCustomGridColor("#123456"))
        assertTrue(CourseAccentColors.isCustomGridColor("475569"))
        assertTrue(CourseAccentColors.isCustomGridColor("#ff00aa"))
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
