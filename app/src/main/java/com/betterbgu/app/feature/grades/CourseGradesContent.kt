package com.betterbgu.app.feature.grades

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.database.CourseGradeItemEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.feature.exams.Bgu4uSourcePill
import com.betterbgu.app.feature.exams.ExamCardModel
import com.betterbgu.app.feature.exams.ExamSittingRow
import com.betterbgu.app.feature.exams.UpcomingExamRow
import com.betterbgu.app.feature.exams.rememberGradeToneColors
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppErrorState
import com.betterbgu.app.ui.theme.AppRefreshBox
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.GezerIcons
import com.betterbgu.app.ui.theme.LocalAcademicYearFormat
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseGradesContent(
    viewModel: CourseGradesViewModel,
    onOpenDistribution: (CourseExamsSectionUi) -> Unit = {},
    onConnectGezer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshClock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AppRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = modifier.fillMaxSize(),
    ) {
        if (uiState.isInitialLoading) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            ReadableWidthContainer(
                modifier = Modifier.fillMaxSize(),
                maxWidth = 760.dp,
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val exams = uiState.exams
                    val showFullEmptyError = !uiState.hasAnyData && !uiState.isRefreshing && uiState.error != null

                    if (!showFullEmptyError) {
                        uiState.error?.let { err ->
                            item(key = "error") {
                                AppErrorBanner(
                                    error = err,
                                    onRetry = viewModel::refresh,
                                    onDismiss = viewModel::dismissError,
                                )
                            }
                        }
                    }

                    exams.error?.let { examErr ->
                        item(key = "exams_error") {
                            AppErrorBanner(
                                error = examErr,
                                onRetry = viewModel::refresh,
                                actionLabel = if (exams.needsCredentialUpdate) "Update credentials" else null,
                                onAction = if (exams.needsCredentialUpdate) onOpenSettings else null,
                                onDismiss = viewModel::dismissExamsError,
                            )
                        }
                    }

                    item(key = "last_updated") {
                        Text(
                            text = if (uiState.lastSyncedAtMs > 0L) {
                                "Last updated: ${formatLastUpdated(uiState.lastSyncedAtMs)}"
                            } else {
                                "Pull down or tap Refresh to load grades and exams"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // 1. Exams section (always visible: upcoming with exact time/room, past/graded
                    // with scans & distribution, or a clear unavailable/connect state)
                    item(key = "exams_section_header") {
                        val yearFormat = LocalAcademicYearFormat.current
                        SectionHeaderRow(
                            title = "Exams",
                            subtitle = exams.semesterTitle?.let {
                                GezerExamRules.formatShortSemesterChip(it, yearFormat)
                            },
                        )
                    }

                    if (exams.hasUpcoming) {
                        item(key = "course_upcoming_exams") {
                            CourseUpcomingExamsCard(
                                upcomingExams = exams.upcomingExams,
                                todayEpochDay = exams.todayEpochDay,
                                onAddSingleToCalendar = { model ->
                                    viewModel.addSingleExamToCalendar(context, model.exam, model.scheduleDetails)
                                },
                            )
                        }
                    }

                    if (exams.hasPastOrGrade) {
                        item(key = "course_past_exams") {
                            CoursePastExamsCard(
                                exams = exams,
                                onToggleShowAllSittings = viewModel::toggleShowAllSittings,
                                onOpenDistribution = { onOpenDistribution(exams) },
                                onOpenOrDownloadPdf = { exam, forceRedownload ->
                                    viewModel.openOrDownloadPdf(context, exam, forceRedownload = forceRedownload)
                                },
                            )
                        }
                    }

                    if (!exams.hasGezerId) {
                        item(key = "connect_gezer_prompt") {
                            ConnectGezerInlineCard(
                                hasUpcomingFromMobitti = exams.hasUpcoming,
                                onConnectClick = onConnectGezer,
                            )
                        }
                    } else if (!exams.hasAnyExamData) {
                        item(key = "course_exams_unavailable") {
                            CourseExamsUnavailableCard(
                                isRefreshing = exams.isRefreshing,
                                hasSyncedOnce = exams.lastSyncedAtMs > 0L,
                                onOpenAllExams = onConnectGezer,
                            )
                        }
                    }

                    // 2. Moodle Grades section
                    item(key = "moodle_grades_header") {
                        SectionHeaderRow(title = "Moodle Grades")
                    }

                    if (showFullEmptyError) {
                        item(key = "error_empty") {
                            AppErrorState(
                                error = uiState.error!!,
                                onRetry = viewModel::refresh,
                            )
                        }
                    } else if (!uiState.hasMoodleGrades && !uiState.isRefreshing) {
                        item(key = "moodle_grades_empty_card") {
                            Surface(
                                shape = StudyCardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Grade,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = if (uiState.lastSyncedAtMs == 0L) {
                                            "Moodle grades haven't been synced yet."
                                        } else {
                                            "No Moodle grade items are published for this course."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = viewModel::refresh) {
                                        Text("Refresh")
                                    }
                                }
                            }
                        }
                    } else if (uiState.hasMoodleGrades) {
                        uiState.courseTotal?.let { hero ->
                            item(key = "hero") {
                                CourseTotalHeroCard(hero = hero)
                            }
                        }

                        items(uiState.categories, key = { it.key }) { group ->
                            GradeCategoryCard(
                                group = group,
                                expandedFeedbackIds = uiState.expandedFeedbackIds,
                                onToggleCategory = { viewModel.toggleCategory(group.key) },
                                onToggleFeedback = viewModel::toggleFeedback,
                                onOpenLink = { url -> openAnnouncementLink(context, url) },
                            )
                        }
                    }

                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (!subtitle.isNullOrBlank()) {
            BidiText(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun CourseUpcomingExamsCard(
    upcomingExams: List<ExamCardModel>,
    todayEpochDay: Long,
    onAddSingleToCalendar: (ExamCardModel) -> Unit,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            shape = StudyCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (upcomingExams.size == 1) "בחינה קרובה" else "בחינות קרובות",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                upcomingExams.forEachIndexed { index, model ->
                    UpcomingExamRow(
                        model = model,
                        todayEpochDay = todayEpochDay,
                        onOpenCourse = {},
                        onAddSingleToCalendar = { onAddSingleToCalendar(model) },
                        showCourseTitle = false,
                    )
                    if (index < upcomingExams.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoursePastExamsCard(
    exams: CourseExamsSectionUi,
    onToggleShowAllSittings: () -> Unit,
    onOpenDistribution: () -> Unit,
    onOpenOrDownloadPdf: (ExamRecordEntity, Boolean) -> Unit,
) {
    val accent = rememberCourseAccent(
        hex = exams.course?.accentColorHex,
        courseId = exams.course?.id ?: 0L,
    )
    val stripColor = accent?.accent ?: MaterialTheme.colorScheme.primary
    val headlineTone = rememberGradeToneColors(exams.headlineGradeValue)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            shape = StudyCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val barWidthPx = 4.dp.toPx()
                        val leftX = if (layoutDirection == LayoutDirection.Rtl) size.width - barWidthPx else 0f
                        drawRect(
                            color = stripColor,
                            topLeft = Offset(leftX, 0f),
                            size = Size(barWidthPx, size.height),
                        )
                    }
                    .padding(start = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "ציוני בחינות",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (exams.pastSittings.isEmpty() && exams.isHeadlineFromBgu4u) {
                            Text(
                                text = "ציון סופי דווח ב-BGU4U",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (exams.pastSittings.isEmpty() && exams.hasHiddenUnattemptedSittings) {
                            Text(
                                text = "אין ציונים שפורסמו עדיין",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (!exams.headlineGradeText.isNullOrBlank()) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = headlineTone.container,
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = exams.headlineGradeText,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = headlineTone.content,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            if (exams.isHeadlineFromBgu4u) {
                                Bgu4uSourcePill()
                            }
                        }
                    }
                }

                if (exams.pastSittings.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    exams.pastSittings.forEachIndexed { index, sitting ->
                        ExamSittingRow(
                            model = sitting,
                            isHighlighted = false,
                            isCourseHeadlineFromBgu4u = exams.isHeadlineFromBgu4u,
                            isSingleSitting = exams.pastSittings.size == 1,
                            onOpenOrDownloadPdf = { forceRedownload ->
                                onOpenOrDownloadPdf(sitting.exam, forceRedownload)
                            },
                        )
                        if (index < exams.pastSittings.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                modifier = Modifier.padding(horizontal = 14.dp),
                            )
                        }
                    }
                }

                val showFooter = exams.canShowDistribution ||
                    exams.hasHiddenUnattemptedSittings ||
                    exams.showAllSittings
                if (showFooter) {
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (exams.hasHiddenUnattemptedSittings || exams.showAllSittings) {
                            TextButton(
                                onClick = onToggleShowAllSittings,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = if (exams.showAllSittings) "הסתר מועדים שלא נבחנת" else "הצג את כל המועדים",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        if (exams.canShowDistribution) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button, onClick = onOpenDistribution),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BarChart,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "התפלגות",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseExamsUnavailableCard(
    isRefreshing: Boolean,
    hasSyncedOnce: Boolean,
    onOpenAllExams: () -> Unit,
) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.EventBusy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (isRefreshing) {
                        "Checking exams..."
                    } else {
                        "No exams available for this course"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = when {
                        isRefreshing -> "Syncing upcoming exams and grades from Gezer and MyBGU."
                        hasSyncedOnce -> "No upcoming or past exams were found in Gezer or MyBGU for this course."
                        else -> "Pull down or tap Refresh to check for exams."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!isRefreshing) {
                TextButton(onClick = onOpenAllExams) {
                    Text("All Exams")
                }
            }
        }
    }
}

@Composable
private fun ConnectGezerInlineCard(
    hasUpcomingFromMobitti: Boolean,
    onConnectClick: () -> Unit,
) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = GezerIcons.CarrotOutlined,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Connect ID for Gezer exams",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (hasUpcomingFromMobitti) {
                        "See past exam grades, scanned notebooks, and grade distributions."
                    } else {
                        "See upcoming exams, grades, scanned notebooks, and distributions."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onConnectClick) {
                Text("Connect")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseTotalHeroCard(hero: CourseTotalHeroUi) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Course Total",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BidiText(
                            text = hero.gradeFormatted,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (hero.letterGradeFormatted.isNotBlank() && hero.letterGradeFormatted != "-") {
                            Text(
                                text = hero.letterGradeFormatted,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                if (hero.totalItemCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Text(
                            text = "${hero.gradedItemCount} / ${hero.totalItemCount} graded",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (hero.progressFraction != null) {
                LinearProgressIndicator(
                    progress = { hero.progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f),
                )
            }

            val metaParts = buildList {
                if (hero.percentageFormatted.isNotBlank() && hero.percentageFormatted != "-") {
                    add(hero.percentageFormatted)
                }
                if (hero.rangeFormatted.isNotBlank() && hero.rangeFormatted != "-") {
                    add("Range: ${hero.rangeFormatted}")
                }
                if (hero.averageFormatted.isNotBlank() && hero.averageFormatted != "-") {
                    add("Class avg: ${hero.averageFormatted}")
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun GradeCategoryCard(
    group: GradeCategoryGroupUi,
    expandedFeedbackIds: Set<String>,
    onToggleCategory: () -> Unit,
    onToggleFeedback: (String) -> Unit,
    onOpenLink: (String) -> Unit,
) {
    Card(
        shape = StudyCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleCategory)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BidiText(
                        text = group.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val subtitleParts = buildList {
                        add("${group.items.size} item(s)")
                        val weight = group.summaryRow?.weightFormatted.orEmpty()
                        if (weight.isNotBlank() && weight != "-") add("Weight: $weight")
                        val avg = group.summaryRow?.averageFormatted.orEmpty()
                        if (avg.isNotBlank() && avg != "-") add("Avg: $avg")
                    }
                    Text(
                        text = subtitleParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val summaryGrade = group.summaryRow?.gradeFormatted.orEmpty()
                if (summaryGrade.isNotBlank() && summaryGrade != "-") {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = summaryGrade,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                Icon(
                    imageVector = if (group.isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (group.isExpanded) "Collapse category" else "Expand category",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = group.isExpanded && group.items.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    group.items.forEach { item ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        GradeItemRow(
                            item = item,
                            isFeedbackExpanded = item.id in expandedFeedbackIds,
                            onToggleFeedback = { onToggleFeedback(item.id) },
                            onOpenLink = onOpenLink,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeItemRow(
    item: CourseGradeItemEntity,
    isFeedbackExpanded: Boolean,
    onToggleFeedback: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    val hasFeedback = item.feedbackHtml.isNotBlank()
    val hasGrade = item.gradeRaw != null ||
        (item.gradeFormatted.isNotBlank() && item.gradeFormatted != "-" && item.gradeFormatted != "–")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (hasFeedback) Modifier.clickable(onClick = onToggleFeedback) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    BidiText(
                        text = item.itemName.ifBlank { "Grade item" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.isLocked) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Locked",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val details = buildList {
                    if (item.weightFormatted.isNotBlank() && item.weightFormatted != "-") {
                        add("Weight: ${item.weightFormatted}")
                    }
                    if (item.rangeFormatted.isNotBlank() && item.rangeFormatted != "-") {
                        add("Range: ${item.rangeFormatted}")
                    }
                    if (item.averageFormatted.isNotBlank() && item.averageFormatted != "-") {
                        add("Avg: ${item.averageFormatted}")
                    }
                }
                if (details.isNotEmpty()) {
                    Text(
                        text = details.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.widthIn(max = 128.dp),
            ) {
                BidiText(
                    text = item.gradeFormatted.ifBlank { "-" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    color = if (hasGrade) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                val subScore = buildList {
                    if (item.percentageFormatted.isNotBlank() && item.percentageFormatted != "-") {
                        add(item.percentageFormatted)
                    }
                    if (item.letterGradeFormatted.isNotBlank() && item.letterGradeFormatted != "-") {
                        add(item.letterGradeFormatted)
                    }
                }.joinToString(" · ")
                if (subScore.isNotBlank()) {
                    Text(
                        text = subScore,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (hasFeedback) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = if (isFeedbackExpanded) "Hide feedback" else "Show feedback",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(visible = isFeedbackExpanded) {
                val feedbackBlocks = androidx.compose.runtime.remember(item.feedbackHtml) {
                    com.betterbgu.app.core.network.MoodleAnnouncementParsers.parseHtmlBlocks(
                        html = item.feedbackHtml,
                        baseUrl = com.betterbgu.app.core.network.MoodleHttpClient.BASE_URL,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) {
                    SelectionContainer {
                        Box(modifier = Modifier.padding(12.dp)) {
                            HtmlBlocksRenderer(
                                blocks = feedbackBlocks,
                                onLinkClick = onOpenLink,
                            )
                        }
                    }
                }
            }
        }
    }
}
