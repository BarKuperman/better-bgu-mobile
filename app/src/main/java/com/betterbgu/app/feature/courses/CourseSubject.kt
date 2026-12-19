package com.betterbgu.app.feature.courses

/** Decorative hints only. Moodle does not provide a standard subject icon. */
internal enum class CourseSubject(vararg names: String) {
    STRUCTURES("data structures", "מבני נתונים", "אלגוריתמים", "algorithms"),
    DATABASES("database", "databases", "בסיסי נתונים", "מסדי נתונים"),
    PROGRAMMING("programming", "תכנות", "software engineering", "הנדסת תוכנה"),
    MATH("calculus", "algebra", "מתמטיקה", "אלגברה", "חדוא", "אינפי", "חשבון דיפרנציאלי"),
    SCIENCE("physics", "פיזיקה", "פיסיקה", "chemistry", "כימיה", "biology", "ביולוגיה"),
    GENERAL;

    private val terms = names.map { " $it " }

    companion object {
        private val separators = Regex("[^\\p{L}]+")
        fun fromTitle(title: String): CourseSubject {
            val words = " " + title.lowercase().replace("״", "").replace("\"", "").replace(separators, " ") + " "
            return entries.firstOrNull { subject -> subject.terms.any(words::contains) } ?: GENERAL
        }
    }
}
