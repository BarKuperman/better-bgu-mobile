package com.betterbgu.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure JVM + Compose helpers for per-course custom accent colors (palette presets, HSV free-choice, and hex).
 */
object CourseAccentColors {

    val PRESET_PALETTE: List<Pair<String, String>> = listOf(
        "#2563EB" to "Blue",
        "#0284C7" to "Sky",
        "#0D9488" to "Teal",
        "#16A34A" to "Green",
        "#65A30D" to "Lime",
        "#D97706" to "Amber",
        "#EA580C" to "Orange",
        "#DC2626" to "Red",
        "#DB2777" to "Pink",
        "#9333EA" to "Purple",
        "#4F46E5" to "Indigo",
        "#475569" to "Slate",
    )

    /**
     * Normalizes a user-typed hex string like "3f51b5" or "#3F51B5" into canonical "#RRGGBB",
     * or returns null if invalid.
     */
    fun normalizeHexOrNull(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("#").uppercase()
        if (cleaned.length != 6) return null
        if (!cleaned.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return "#$cleaned"
    }

    /**
     * Parses a canonical or raw 6-digit hex color into an opaque 0xFFRRGGBB ARGB Int.
     */
    fun parseArgbOrNull(raw: String?): Int? {
        val norm = normalizeHexOrNull(raw) ?: return null
        val rgb = norm.substring(1).toIntOrNull(16) ?: return null
        return (0xFF shl 24) or rgb
    }

    fun formatHex(argb: Int): String {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return "#%02X%02X%02X".format(r, g, b)
    }

    /**
     * Pure JVM HSV (hue 0..360, sat 0..1, value 0..1) to opaque ARGB Int.
     */
    fun hsvToArgb(hue: Float, saturation: Float, value: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (rf, gf, bf) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rf + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((gf + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((bf + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Pure JVM ARGB Int to Triple(hue 0..360, saturation 0..1, value 0..1).
     */
    fun argbToHsv(argb: Int): Triple<Float, Float, Float> {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val delta = cMax - cMin

        val hue = when {
            delta == 0f -> 0f
            cMax == r -> 60f * (((g - b) / delta) % 6f)
            cMax == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = if (cMax == 0f) 0f else delta / cMax
        return Triple(hue, sat, cMax)
    }

    fun toComposeColorOrNull(hex: String?): Color? {
        val argb = parseArgbOrNull(hex) ?: return null
        return Color(argb)
    }
}

data class ResolvedCourseAccent(
    val accent: Color,
    val container: Color,
    val onContainer: Color,
    val onAccent: Color,
)

@Composable
fun rememberCourseAccent(hex: String?): ResolvedCourseAccent? {
    val base = CourseAccentColors.toComposeColorOrNull(hex) ?: return null
    val isDark = isSystemInDarkTheme()
    val container = if (isDark) {
        base.copy(alpha = 0.24f)
    } else {
        base.copy(alpha = 0.14f)
    }
    val onContainer = if (isDark) {
        // Lighten slightly for dark backgrounds so text/icons stay crisp
        Color(
            red = (base.red * 0.55f + 0.45f).coerceIn(0f, 1f),
            green = (base.green * 0.55f + 0.45f).coerceIn(0f, 1f),
            blue = (base.blue * 0.55f + 0.45f).coerceIn(0f, 1f),
            alpha = 1f,
        )
    } else {
        // Darken slightly for light surfaces
        Color(
            red = (base.red * 0.72f).coerceIn(0f, 1f),
            green = (base.green * 0.72f).coerceIn(0f, 1f),
            blue = (base.blue * 0.72f).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }
    val onAccent = if (base.luminance() > 0.52f) Color(0xFF111827) else Color.White
    return ResolvedCourseAccent(
        accent = base,
        container = container,
        onContainer = onContainer,
        onAccent = onAccent,
    )
}
