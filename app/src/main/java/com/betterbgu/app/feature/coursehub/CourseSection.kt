package com.betterbgu.app.feature.coursehub

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector

enum class CourseSection(
    val routeKey: String,
    val label: String,
    val icon: ImageVector,
) {
    COURSE_PAGE("course_page", "Course Page", Icons.AutoMirrored.Outlined.Article),
    VIDEOS("videos", "Videos", Icons.Outlined.VideoLibrary),
    FILES("files", "Files", Icons.Outlined.Folder),
    ASSIGNMENTS("assignments", "Assignments", Icons.AutoMirrored.Outlined.Assignment),
    QUIZZES("quizzes", "Quizzes", Icons.Outlined.Quiz),
    GRADES("grades", "Grades & Exams", Icons.Outlined.Grade),
    ANNOUNCEMENTS("announcements", "Announcements", Icons.Outlined.Campaign),
    FORUMS("forums", "Forums", Icons.Outlined.Forum),
    ZOOM("zoom", "Zoom", Icons.Outlined.Videocam),
    SYLLABUS("syllabus", "Syllabus", Icons.AutoMirrored.Outlined.MenuBook);

    companion object {
        fun fromRouteKey(raw: String?): CourseSection {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.routeKey == normalized } ?: COURSE_PAGE
        }
    }
}
