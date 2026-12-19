package com.betterbgu.app.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Architecture
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.ui.graphics.vector.ImageVector
import com.betterbgu.app.feature.courses.CourseSubject

/**
 * Curated per-course logos selectable in Course Details & Appearance.
 * Stored as [key] in `courses.iconKey` (`null` means Auto from course title).
 */
enum class CourseIconOption(
    val key: String,
    val label: String,
) {
    CODE("code", "Code"),
    HUB("hub", "Graphs"),
    STORAGE("storage", "Data"),
    TERMINAL("terminal", "Systems"),
    MEMORY("memory", "Hardware"),
    FUNCTIONS("functions", "Math"),
    CALCULATE("calculate", "Stats"),
    SCIENCE("science", "Science"),
    BIOTECH("biotech", "Biotech"),
    PSYCHOLOGY("psychology", "AI / Mind"),
    SECURITY("security", "Security"),
    LANGUAGE("language", "Global"),
    MENU_BOOK("menu_book", "Reading"),
    SCHOOL("school", "Seminar"),
    ARCHITECTURE("architecture", "Design"),
    LAYERS("layers", "General"),
}

fun CourseIconOption.imageVector(): ImageVector = when (this) {
    CourseIconOption.CODE -> Icons.Outlined.Code
    CourseIconOption.HUB -> Icons.Outlined.Hub
    CourseIconOption.STORAGE -> Icons.Outlined.Storage
    CourseIconOption.TERMINAL -> Icons.Outlined.Terminal
    CourseIconOption.MEMORY -> Icons.Outlined.Memory
    CourseIconOption.FUNCTIONS -> Icons.Outlined.Functions
    CourseIconOption.CALCULATE -> Icons.Outlined.Calculate
    CourseIconOption.SCIENCE -> Icons.Outlined.Science
    CourseIconOption.BIOTECH -> Icons.Outlined.Biotech
    CourseIconOption.PSYCHOLOGY -> Icons.Outlined.Psychology
    CourseIconOption.SECURITY -> Icons.Outlined.Security
    CourseIconOption.LANGUAGE -> Icons.Outlined.Language
    CourseIconOption.MENU_BOOK -> Icons.AutoMirrored.Outlined.MenuBook
    CourseIconOption.SCHOOL -> Icons.Outlined.School
    CourseIconOption.ARCHITECTURE -> Icons.Outlined.Architecture
    CourseIconOption.LAYERS -> Icons.Outlined.Layers
}

/**
 * Pure JVM rules for course logos and course metadata formatting.
 */
object CourseIconRules {

    fun fromKeyOrNull(key: String?): CourseIconOption? {
        val cleaned = key?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return CourseIconOption.entries.firstOrNull { it.key == cleaned }
    }

    fun defaultForTitle(courseTitle: String): CourseIconOption = when (CourseSubject.fromTitle(courseTitle)) {
        CourseSubject.STRUCTURES -> CourseIconOption.HUB
        CourseSubject.DATABASES -> CourseIconOption.STORAGE
        CourseSubject.PROGRAMMING -> CourseIconOption.CODE
        CourseSubject.MATH -> CourseIconOption.FUNCTIONS
        CourseSubject.SCIENCE -> CourseIconOption.SCIENCE
        CourseSubject.GENERAL -> CourseIconOption.LAYERS
    }

    fun resolve(iconKey: String?, courseTitle: String): CourseIconOption =
        fromKeyOrNull(iconKey) ?: defaultForTitle(courseTitle)

    /**
     * Splits Moodle's flattened `teachers` string (comma, semicolon, or newline separated) into
     * clean, deduplicated staff names while preserving original order.
     */
    fun parseCourseStaff(teachers: String?): List<String> {
        if (teachers.isNullOrBlank()) return emptyList()
        val seen = linkedSetOf<String>()
        teachers.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { seen.add(it) }
        return seen.toList()
    }
}
