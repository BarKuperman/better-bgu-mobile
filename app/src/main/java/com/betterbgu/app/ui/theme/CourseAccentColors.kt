package com.betterbgu.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.compositeOver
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

    // Derive the default from the Moodle ID, independent of list order, pinning and filters.
    private val defaults = listOf("#9969EF", "#259DDE", "#E78C32", "#11AD89", "#DF608F", "#607DE1")

    fun defaultHex(courseId: Long): String = defaults[courseId.mod(defaults.size)]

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

    /** 11 presets paired with 1 rainbow custom-color swatch to form a 2x6 grid in Course Details. */
    val DETAIL_GRID_PRESETS: List<Pair<String, String>> = PRESET_PALETTE.filterNot { it.first == "#475569" }

    /**
     * Returns `true` when [savedAccentHex] is an explicit custom hex that does not match any of
     * the 11 [DETAIL_GRID_PRESETS] swatches.
     */
    fun isCustomGridColor(savedAccentHex: String?): Boolean {
        val normalized = normalizeHexOrNull(savedAccentHex) ?: return false
        return DETAIL_GRID_PRESETS.none { (presetHex, _) -> presetHex.equals(normalized, ignoreCase = true) }
    }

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

internal fun resolveCourseAccent(base: Color, surface: Color): ResolvedCourseAccent {
    val dark = surface.luminance() < 0.18f
    val target = if (dark) Color.White else Color.Black
    val container = base.copy(alpha = if (dark) 0.20f else 0.12f).compositeOver(surface)

    // Blend toward the foreground until even extreme user colors are legible.
    fun readableOn(background: Color): Color {
        val bg = background.luminance()
        for (step in 0..20) {
            val candidate = target.copy(alpha = step / 20f).compositeOver(base)
            val fg = candidate.luminance()
            if ((max(fg, bg) + 0.05f) / (min(fg, bg) + 0.05f) >= 4.5f) return candidate
        }
        return if (bg > 0.179f) Color.Black else Color.White
    }

    val accent = readableOn(surface)
    return ResolvedCourseAccent(
        accent = accent,
        container = container,
        onContainer = readableOn(container),
        onAccent = if (accent.luminance() > 0.179f) Color.Black else Color.White,
    )
}

@Composable
fun rememberCourseAccent(hex: String?, courseId: Long? = null): ResolvedCourseAccent? {
    val surface = MaterialTheme.colorScheme.surface
    return remember(hex, courseId, surface) {
        val base = CourseAccentColors.toComposeColorOrNull(hex)
            ?: courseId?.let { CourseAccentColors.toComposeColorOrNull(CourseAccentColors.defaultHex(it)) }
        base?.let { resolveCourseAccent(it, surface) }
    }
}
