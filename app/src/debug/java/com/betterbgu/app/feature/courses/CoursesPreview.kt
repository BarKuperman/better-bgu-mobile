package com.betterbgu.app.feature.courses

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.ThemeMode
import com.betterbgu.app.ui.theme.BetterBguTheme

@Preview(name = "Courses · OLED", widthDp = 390, heightDp = 800)
@Composable
fun OledCoursesPreview() = CoursesPreview(ThemeMode.DARK)

@Preview(name = "Courses · Light", widthDp = 390, heightDp = 800)
@Composable
fun LightCoursesPreview() = CoursesPreview(ThemeMode.LIGHT)

@Preview(name = "Courses · Large text", widthDp = 320, heightDp = 720, fontScale = 1.5f)
@Composable
fun LargeTextCoursesPreview() = CoursesPreview(ThemeMode.LIGHT)

@Composable
private fun CoursesPreview(mode: ThemeMode) {
    val lecture = ContinueWatchingItem(
        lectureId = 1, courseId = 6, lectureTitle = "Graph traversal", courseName = "Data Structures",
        thumbnailUrl = null, durationText = "", isDualStream = true, viewUrl = "",
        positionMs = 3_000_000, durationMs = 4_680_000, updatedAt = 0,
    )
    val courses = listOf(
        "Data Structures" to "Dr. Maya Levi",
        "Calculus II" to "Prof. Amir Cohen",
        "Systems Programming" to "Dr. Yael Bar",
        "פיזיקה 1 (203.1.1141)" to "ד״ר נועה לוי",
        "Database Systems" to "Prof. Dan Katz",
    ).mapIndexed { i, (name, teacher) ->
        CourseEntity(
            id = 6L + i, fullname = name, shortname = name, teachers = teacher,
            isFavourite = true, isInProgress = true,
            courseCategory = "", viewUrl = "", courseImage = null,
        )
    }
    var state by remember {
        mutableStateOf(
            CoursesUiState(
                isInitialLoading = false, courses = courses, urgentDeadlinesCount = 2,
                totalUnreadAnnouncements = 3, watchlistCount = 1,
                continueWatching = listOf(
                    lecture,
                    lecture.copy(lectureId = 2, lectureTitle = "הרצאה 7 – עצים", durationMs = 0),
                ),
            ),
        )
    }
    BetterBguTheme(settings = AppSettings(themeMode = mode, amoledDark = true)) {
        CoursesContent(
            state = state, snackbar = remember { SnackbarHostState() },
            onOpenCourse = {}, onPlay = {},
            onDismissContinueWatching = { state = state.copy(continueWatching = emptyList()) },
            onWatchlist = {}, onDeadlines = {}, onUpdates = {},
            onRefresh = {}, onDismissError = {}, onAccent = { _, _ -> }, onSync = {},
            onSelect = { state = state.copy(selectedFilter = it) },
            onSearch = { query ->
                state = state.copy(searchQuery = query, courses = courses.filter { it.fullname.contains(query, true) })
            },
        )
    }
}
